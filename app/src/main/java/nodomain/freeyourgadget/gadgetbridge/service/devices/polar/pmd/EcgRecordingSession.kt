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
package nodomain.freeyourgadget.gadgetbridge.service.devices.polar.pmd

import androidx.annotation.VisibleForTesting
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.database.DBHelper
import nodomain.freeyourgadget.gadgetbridge.devices.polar.PolarEcgDataProvider
import nodomain.freeyourgadget.gadgetbridge.entities.DaoSession
import nodomain.freeyourgadget.gadgetbridge.entities.PolarEcgDataSample
import nodomain.freeyourgadget.gadgetbridge.entities.PolarEcgSummarySample
import nodomain.freeyourgadget.gadgetbridge.entities.PolarEcgSummarySampleDao
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import org.slf4j.LoggerFactory
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Persists one ECG recording streamed from a Polar sensor into [PolarEcgSummarySample] /
 * [PolarEcgDataSample], read back by [PolarEcgDataProvider]. Samples are microvolts, stored in
 * chunks of [CHUNK_SAMPLES] with contiguous indices: index `i` is at
 * `startTimestamp + i / sampleRate`.
 *
 * All database work runs in order on one shared thread, `polar-ecg-db`, so the BLE and main
 * threads never wait for the database lock, and a close is always stored before the next
 * recording's orphan check. If the process dies first, the record stays open and
 * [closeOrphans] closes it at its last stored chunk on the next start.
 */
class EcgRecordingSession private constructor(
    startTimestamp: Long,
    val sampleRate: Float,
) {
    private val queuedAppends = AtomicInteger()
    private val closed = AtomicBoolean()

    /** Id of the summary row; null until it is stored, or if storing it failed. */
    @Volatile
    var ecgId: Long? = null
        private set

    // only touched on the executor thread
    private val buffer = IntArray(CHUNK_SAMPLES)
    private var buffered = 0
    private var chunks = 0
    private var failedChunks = 0
    private var storedSamples = 0
    private var lastSampleTimestamp = startTimestamp
    private var finished = false

    /** True once [close] was called; the close itself may still be queued. */
    val isClosed: Boolean
        get() = closed.get()

    /**
     * Queues [values] (microvolts, not modified afterwards) as the next samples; the last one is
     * at [lastSampleTimestamp] ms. Returns false if they were dropped: the session is closed, or
     * storage is more than [MAX_QUEUED_APPENDS] frames behind.
     */
    fun append(values: IntArray, lastSampleTimestamp: Long): Boolean {
        if (closed.get()) {
            LOG.warn("ECG record {}: dropping {} samples, session already closed", ecgId, values.size)
            return false
        }
        if (queuedAppends.incrementAndGet() > MAX_QUEUED_APPENDS) {
            queuedAppends.decrementAndGet()
            LOG.warn("ECG record {}: storage is {} frames behind, dropping {} samples", ecgId, MAX_QUEUED_APPENDS, values.size)
            return false
        }
        executor.execute {
            queuedAppends.decrementAndGet()
            store(values, lastSampleTimestamp)
        }
        return true
    }

    private fun store(values: IntArray, lastSampleTimestamp: Long) {
        if (finished || ecgId == null) {
            return
        }
        for (v in values) {
            buffer[buffered++] = v
            if (buffered == CHUNK_SAMPLES) {
                flush()
            }
        }
        if (lastSampleTimestamp < this.lastSampleTimestamp) {
            LOG.warn("ECG record {}: sample time went backwards ({} < {})", ecgId, lastSampleTimestamp, this.lastSampleTimestamp)
        } else {
            this.lastSampleTimestamp = lastSampleTimestamp
        }
    }

    /**
     * Writes the buffered samples as the next chunk. A chunk that fails to store is dropped and
     * counted; the next one keeps its index, so the stored indices stay contiguous.
     */
    private fun flush() {
        val id = ecgId ?: return
        if (buffered == 0) {
            return
        }
        val count = buffered
        buffered = 0
        val chunk = PolarEcgDataSample(id, storedSamples, count, PolarEcgDataProvider.encode(buffer, count))
        try {
            acquireWrite().use { db ->
                if (loadRecord(db.daoSession, id) == null) {
                    LOG.warn("ECG record {} was deleted while recording, storing nothing more", id)
                    finished = true
                    return
                }
                db.daoSession.polarEcgDataSampleDao.insert(chunk)
            }
        } catch (e: Exception) {
            failedChunks++
            LOG.error("ECG record {}: failed to store {} samples from index {}", id, count, storedSamples, e)
            return
        }
        chunks++
        storedSamples += count
    }

    /**
     * Ends the recording at the last appended sample, after the samples queued before it are
     * stored. A record without samples is deleted. Calling this more than once does nothing.
     */
    fun close(measuredSampleRate: Float? = null, gapCount: Int? = null) {
        if (closed.getAndSet(true)) {
            return
        }
        executor.execute { finish(measuredSampleRate, gapCount) }
    }

    private fun finish(measuredSampleRate: Float?, gapCount: Int?) {
        val id = ecgId ?: return
        try {
            acquireWrite().use { db ->
                val dao = db.daoSession.polarEcgSummarySampleDao
                val record = loadRecord(db.daoSession, id)
                if (record == null) {
                    LOG.warn("ECG record {} was deleted before it was closed, dropping {} buffered samples", id, buffered)
                    finished = true
                    return
                }
                if (!finished) {
                    flush()
                }
                finished = true
                if (storedSamples == 0) {
                    LOG.info("ECG record {} has no samples, deleting it", id)
                    dao.delete(record)
                    return
                }
                record.endTimestamp = lastSampleTimestamp
                // a lost chunk is a hole in the samples, which makes any measured rate wrong
                record.measuredSampleRate = measuredSampleRate?.takeIf { it > 0f && failedChunks == 0 }
                record.gapCount = if (failedChunks == 0) gapCount else (gapCount ?: 0) + failedChunks
                dao.update(record)
                LOG.info(
                    "ECG record {} closed: {} samples in {} chunks, {} ms, {} gaps, measured {} Hz (nominal {} Hz)",
                    id, storedSamples, chunks, lastSampleTimestamp - record.startTimestamp, record.gapCount, record.measuredSampleRate, sampleRate
                )
            }
        } catch (e: Exception) {
            LOG.error("ECG record {}: failed to close, it will be closed as an orphan later", id, e)
        }
    }

    private fun create(device: GBDevice, startTimestamp: Long, onStoreFailed: (EcgRecordingSession) -> Unit) {
        try {
            acquireWrite().use { db ->
                val session = db.daoSession
                val deviceId = requireNotNull(DBHelper.getDevice(device, session).id)
                closeOrphans(session, deviceId)
                val record = PolarEcgSummarySample().apply {
                    this.deviceId = deviceId
                    userId = requireNotNull(DBHelper.getUser(session).id)
                    this.startTimestamp = startTimestamp
                    endTimestamp = null
                    this.sampleRate = this@EcgRecordingSession.sampleRate
                }
                ecgId = session.polarEcgSummarySampleDao.insert(record)
                LOG.info("ECG record {} started at {} for {}, {} Hz", ecgId, startTimestamp, device.address, sampleRate)
            }
        } catch (e: Exception) {
            LOG.error("Could not create the ECG record for {}", device.address, e)
            try {
                onStoreFailed(this)
            } catch (e: Exception) {
                LOG.error("ECG store failure handler failed", e)
            }
        }
    }

    companion object {
        private val LOG = LoggerFactory.getLogger(EcgRecordingSession::class.java)

        /** Samples per stored chunk: one second at the H10's 130 Hz. */
        const val CHUNK_SAMPLES = 130

        /** Appends that may wait for storage, about two minutes of H10 frames. */
        const val MAX_QUEUED_APPENDS = 256

        private const val IDLE_SECONDS = 10L

        private val executor = ThreadPoolExecutor(1, 1, IDLE_SECONDS, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
            Thread(r, "polar-ecg-db")
        }.apply { allowCoreThreadTimeOut(true) }

        private fun acquireWrite() = GBApplication.app().databaseManager.acquireWrite()

        /** Reads the record from the database, not from the DAO's identity cache. */
        private fun loadRecord(session: DaoSession, ecgId: Long): PolarEcgSummarySample? =
            session.polarEcgSummarySampleDao.queryBuilder()
                .where(PolarEcgSummarySampleDao.Properties.EcgId.eq(ecgId))
                .unique()

        /** Waits for the storage work queued so far. For tests; never call it on the main thread. */
        @VisibleForTesting
        @JvmStatic
        fun awaitQueued() {
            executor.submit {}.get(10, TimeUnit.SECONDS)
        }

        /**
         * Starts a recording for [device] whose first sample is at [startTimestamp] ms. If the
         * record cannot be created, [onStoreFailed] is called on the storage thread and the
         * session stores nothing.
         */
        @JvmStatic
        fun start(
            device: GBDevice,
            startTimestamp: Long,
            sampleRate: Float,
            onStoreFailed: (EcgRecordingSession) -> Unit = {},
        ): EcgRecordingSession {
            require(sampleRate > 0f) { "sample rate must be positive: $sampleRate" }
            val session = EcgRecordingSession(startTimestamp, sampleRate)
            executor.execute { session.create(device, startTimestamp, onStoreFailed) }
            return session
        }

        /**
         * Closes the records of a device that have no end timestamp (the app died while
         * recording) at their last stored sample, and deletes those without samples.
         */
        @JvmStatic
        fun closeOrphans(session: DaoSession, deviceId: Long): Int {
            val dao = session.polarEcgSummarySampleDao
            val orphans = dao.queryBuilder()
                .where(
                    PolarEcgSummarySampleDao.Properties.DeviceId.eq(deviceId),
                    PolarEcgSummarySampleDao.Properties.EndTimestamp.isNull
                )
                .list()
            for (orphan in orphans) {
                if (PolarEcgDataProvider.storedSampleCount(session, requireNotNull(orphan.ecgId)) == 0) {
                    LOG.warn("Deleting empty orphaned ECG record {}", orphan.ecgId)
                    dao.delete(orphan)
                    continue
                }
                orphan.endTimestamp = PolarEcgDataProvider.estimatedEnd(session, orphan)
                LOG.warn("Closing orphaned ECG record {} at {}", orphan.ecgId, orphan.endTimestamp)
                dao.update(orphan)
            }
            return orphans.size
        }
    }
}
