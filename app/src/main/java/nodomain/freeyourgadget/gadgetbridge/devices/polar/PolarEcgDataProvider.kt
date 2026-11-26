/*  Copyright (C) 2026 devindudeman

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.devices.polar

import nodomain.freeyourgadget.gadgetbridge.database.DBHelper
import nodomain.freeyourgadget.gadgetbridge.devices.EcgDataProvider
import nodomain.freeyourgadget.gadgetbridge.entities.DaoSession
import nodomain.freeyourgadget.gadgetbridge.entities.PolarEcgDataSampleDao
import nodomain.freeyourgadget.gadgetbridge.entities.PolarEcgSummarySample
import nodomain.freeyourgadget.gadgetbridge.entities.PolarEcgSummarySampleDao
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.EcgRecord
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * ECG recorded on the phone from a Polar sensor (see
 * [nodomain.freeyourgadget.gadgetbridge.service.devices.polar.pmd.EcgRecordingSession]), stored
 * as µV chunks. A recording in progress is returned with the chunks stored so far.
 */
class PolarEcgDataProvider(
    private val device: GBDevice,
    private val session: DaoSession,
) : EcgDataProvider {
    override fun getRecords(): List<EcgRecord> {
        val dbDevice = DBHelper.findDevice(device, session) ?: return emptyList()
        return session.polarEcgSummarySampleDao.queryBuilder()
            .where(PolarEcgSummarySampleDao.Properties.DeviceId.eq(dbDevice.id))
            .orderDesc(PolarEcgSummarySampleDao.Properties.StartTimestamp)
            .list()
            .map { summary ->
                EcgRecord(
                    requireNotNull(summary.ecgId),
                    summary.startTimestamp,
                    summary.endTimestamp ?: estimatedEnd(session, summary),
                    sampleRate(summary),
                    null,
                    null,
                    0,
                    emptyList(),
                )
            }
    }

    /** Samples in mV, converted from the stored µV. A short or corrupt chunk yields what it holds. */
    override fun getSamples(record: EcgRecord): FloatArray {
        val chunks = session.polarEcgDataSampleDao.queryBuilder()
            .where(PolarEcgDataSampleDao.Properties.EcgId.eq(record.id))
            .orderAsc(PolarEcgDataSampleDao.Properties.FirstSampleIndex)
            .list()
        val counts = chunks.map { minOf(it.sampleCount, it.samples.size / 4).coerceAtLeast(0) }
        val values = FloatArray(counts.sum())
        var i = 0
        chunks.forEachIndexed { c, chunk ->
            val buf = ByteBuffer.wrap(chunk.samples).order(ByteOrder.LITTLE_ENDIAN)
            repeat(counts[c]) { values[i++] = buf.getInt() / 1000f }
        }
        return values
    }

    companion object {
        /** Encodes the first [count] values as int32 little-endian. */
        @JvmStatic
        fun encode(values: IntArray, count: Int): ByteArray {
            val buf = ByteBuffer.allocate(count * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until count) {
                buf.putInt(values[i])
            }
            return buf.array()
        }

        /** The measured rate if the sensor timestamps gave one, else the nominal rate. */
        @JvmStatic
        fun sampleRate(summary: PolarEcgSummarySample): Float =
            summary.measuredSampleRate?.takeIf { it > 0f } ?: summary.sampleRate

        /** Number of samples stored for a record. */
        @JvmStatic
        fun storedSampleCount(session: DaoSession, ecgId: Long): Int =
            session.database.rawQuery(
                "SELECT MAX(${PolarEcgDataSampleDao.Properties.FirstSampleIndex.columnName}" +
                    " + ${PolarEcgDataSampleDao.Properties.SampleCount.columnName})" +
                    " FROM ${PolarEcgDataSampleDao.TABLENAME}" +
                    " WHERE ${PolarEcgDataSampleDao.Properties.EcgId.columnName} = ?",
                arrayOf(ecgId.toString())
            ).use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getInt(0) else 0
            }

        /** Time of the last stored sample, for records that were never closed. */
        @JvmStatic
        fun estimatedEnd(session: DaoSession, summary: PolarEcgSummarySample): Long {
            val last = storedSampleCount(session, requireNotNull(summary.ecgId)) - 1
            val rate = sampleRate(summary)
            if (last <= 0 || rate <= 0f) {
                return summary.startTimestamp
            }
            return summary.startTimestamp + Math.round(last * 1000.0 / rate)
        }
    }
}
