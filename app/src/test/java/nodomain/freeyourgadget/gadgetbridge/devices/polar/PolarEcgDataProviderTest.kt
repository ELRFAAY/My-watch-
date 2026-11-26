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

import nodomain.freeyourgadget.gadgetbridge.service.devices.polar.pmd.EcgRecordingSession
import nodomain.freeyourgadget.gadgetbridge.service.devices.polar.pmd.EcgRecordingSession.Companion.CHUNK_SAMPLES
import nodomain.freeyourgadget.gadgetbridge.service.devices.polar.pmd.EcgRecordingSession.Companion.MAX_QUEUED_APPENDS
import nodomain.freeyourgadget.gadgetbridge.database.DBHelper
import nodomain.freeyourgadget.gadgetbridge.entities.PolarEcgDataSample
import nodomain.freeyourgadget.gadgetbridge.entities.PolarEcgDataSampleDao
import nodomain.freeyourgadget.gadgetbridge.entities.PolarEcgSummarySample
import nodomain.freeyourgadget.gadgetbridge.test.TestBase
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

class PolarEcgDataProviderTest : TestBase() {
    private val device by lazy { createDummyGDevice("AA:BB:CC:DD:EE:10") }
    private val provider get() = PolarEcgDataProvider(device, daoSession)

    /** The session stores on its own thread, which needs the write lock TestBase holds. */
    @Before
    fun releaseTestLock() {
        releaseDbHandler()
    }

    /** Nothing queued by one test may run into the next one's database. */
    @After
    fun drainStorage() {
        EcgRecordingSession.awaitQueued()
    }

    /** Waits for the storage thread, then reads fresh rows. */
    private fun stored() {
        EcgRecordingSession.awaitQueued()
        daoSession.clear()
    }

    @Test
    fun writeAndReadBack() {
        val session = EcgRecordingSession.start(device, 10_000L, 130f)
        assertTrue(session.append(intArrayOf(1000, -500, 0), 10_015L))
        assertTrue(session.append(intArrayOf(250, 2000, -8_388_608), 10_031L))
        session.close(129.5f, 0)
        stored()

        val record = provider.records.single()
        assertEquals(session.ecgId, record.id)
        assertEquals(10_000L, record.startTimestamp)
        assertEquals(10_031L, record.endTimestamp)
        assertEquals("measured rate wins", 129.5f, record.sampleRateHz, 0f)
        // stored in uV, returned in mV
        assertArrayEquals(floatArrayOf(1.0f, -0.5f, 0f, 0.25f, 2.0f, -8388.608f), provider.getSamples(record), 1e-3f)

        val summary = daoSession.polarEcgSummarySampleDao.load(session.ecgId!!)
        assertEquals(130f, summary.sampleRate, 0f)
        assertEquals(0, summary.gapCount)
    }

    @Test
    fun chunksReassembleInOrderWithShortLastChunk() {
        val session = EcgRecordingSession.start(device, 0L, 130f)
        // frames of 73 samples, like the H10 at MTU 232: 5 frames = 2 full chunks + 105
        repeat(5) { f -> session.append(IntArray(73) { f * 73 + it }, f * 561L) }
        stored()
        assertEquals("only full chunks are written while recording", 2L, daoSession.polarEcgDataSampleDao.count())
        session.close()
        stored()

        val chunks = daoSession.polarEcgDataSampleDao.loadAll().sortedBy { it.firstSampleIndex }
        assertEquals(listOf(0, CHUNK_SAMPLES, 2 * CHUNK_SAMPLES), chunks.map { it.firstSampleIndex })
        assertEquals(listOf(CHUNK_SAMPLES, CHUNK_SAMPLES, 365 - 2 * CHUNK_SAMPLES), chunks.map { it.sampleCount })
        assertEquals(4 * chunks[2].sampleCount, chunks[2].samples.size)

        assertEquals(365, PolarEcgDataProvider.storedSampleCount(daoSession, session.ecgId!!))
        val values = provider.getSamples(provider.records.single())
        assertArrayEquals(FloatArray(365) { it / 1000f }, values, 1e-6f)
    }

    @Test
    fun recordInProgressReadsStoredChunks() {
        val session = EcgRecordingSession.start(device, 0L, 100f)
        session.append(IntArray(250) { it }, 2_490L)
        stored()

        val record = provider.records.single()
        assertEquals("end from the last stored sample", 1_290L, record.endTimestamp)
        assertEquals(100f, record.sampleRateHz, 0f)
        assertArrayEquals("only the full chunk is stored yet", FloatArray(CHUNK_SAMPLES) { it / 1000f }, provider.getSamples(record), 1e-6f)
        session.close()
        stored()
        assertEquals(250, provider.getSamples(provider.records.single()).size)
    }

    @Test
    fun recordsAreNewestFirst() {
        for (start in listOf(1_000L, 3_000L, 2_000L)) {
            EcgRecordingSession.start(device, start, 130f).apply {
                append(intArrayOf(1), start)
                close()
            }
        }
        stored()
        assertEquals(listOf(3_000L, 2_000L, 1_000L), provider.records.map { it.startTimestamp })
    }

    @Test
    fun emptyRecordIsDeletedAndCloseIsIdempotent() {
        val session = EcgRecordingSession.start(device, 1_000L, 130f)
        session.close()
        session.close()
        assertTrue(session.isClosed)
        assertFalse("append after close", session.append(intArrayOf(1), 2_000L))
        stored()
        assertTrue(provider.records.isEmpty())
        assertEquals(0, daoSession.polarEcgDataSampleDao.count())
    }

    @Test
    fun orphanIsClosedAtItsLastStoredChunk() {
        val crashed = EcgRecordingSession.start(device, 0L, 100f)
        crashed.append(IntArray(201) { it }, 2_000L)
        // never closed: the app "crashed", the 71 buffered samples are lost
        stored()
        assertNull(daoSession.polarEcgSummarySampleDao.load(crashed.ecgId!!).endTimestamp)

        val next = EcgRecordingSession.start(device, 5_000L, 100f)
        stored()
        assertEquals(1_290L, daoSession.polarEcgSummarySampleDao.load(crashed.ecgId!!).endTimestamp)
        assertNull(daoSession.polarEcgSummarySampleDao.load(next.ecgId!!).endTimestamp)
        assertEquals(CHUNK_SAMPLES, provider.getSamples(provider.records.last()).size)
    }

    @Test
    fun emptyOrphanIsDeleted() {
        val crashed = EcgRecordingSession.start(device, 0L, 100f)
        crashed.append(IntArray(10), 100L)
        EcgRecordingSession.start(device, 5_000L, 100f)
        stored()
        assertNull(daoSession.polarEcgSummarySampleDao.load(crashed.ecgId!!))
        assertEquals(1, provider.records.size)
    }

    @Test
    fun appendDropsInsteadOfBlockingWhenStorageIsBehind() {
        val locked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = thread {
            app.databaseManager.acquireWrite().use {
                locked.countDown()
                release.await()
            }
        }
        locked.await()

        val session = EcgRecordingSession.start(device, 0L, 130f)
        repeat(MAX_QUEUED_APPENDS) { assertTrue(session.append(IntArray(10) { 1 }, it.toLong())) }
        assertFalse("queue full", session.append(IntArray(10) { 1 }, 999L))

        release.countDown()
        holder.join()
        session.close()
        stored()
        assertEquals(10 * MAX_QUEUED_APPENDS, provider.getSamples(provider.records.single()).size)
    }

    @Test
    fun failedFlushCountsAsGap() {
        val session = EcgRecordingSession.start(device, 0L, 130f)
        stored()
        val id = session.ecgId!!
        // without its table, the first chunk fails to store
        daoSession.database.execSQL("DROP TABLE ${PolarEcgDataSampleDao.TABLENAME}")
        session.append(IntArray(CHUNK_SAMPLES) { 1 }, 1_000L)
        stored()
        PolarEcgDataSampleDao.createTable(daoSession.database, false)
        session.append(IntArray(10) { 2 }, 1_100L)
        session.close(130.1f, 0)
        stored()

        val summary = daoSession.polarEcgSummarySampleDao.load(id)
        assertEquals(1, summary.gapCount)
        assertNull("a lost chunk invalidates the measured rate", summary.measuredSampleRate)
        val chunk = daoSession.polarEcgDataSampleDao.loadAll().single()
        assertEquals("indices stay contiguous", 0, chunk.firstSampleIndex)
        assertEquals(10, chunk.sampleCount)
    }

    @Test
    fun recordDeletedWhileRecordingStoresNothingMore() {
        val session = EcgRecordingSession.start(device, 0L, 130f)
        stored()
        daoSession.polarEcgSummarySampleDao.deleteByKey(session.ecgId!!)
        session.append(IntArray(2 * CHUNK_SAMPLES) { 1 }, 2_000L)
        session.close(130f, 0)
        stored()
        assertEquals(0, daoSession.polarEcgSummarySampleDao.count())
        assertEquals(0, daoSession.polarEcgDataSampleDao.count())
    }

    @Test
    fun shortBlobIsReadAsFarAsItGoes() {
        val dbDeviceId = DBHelper.getDevice(device, daoSession).id!!
        val dbUserId = DBHelper.getUser(daoSession).id!!
        val id = daoSession.polarEcgSummarySampleDao.insert(
            PolarEcgSummarySample().apply {
                deviceId = dbDeviceId
                userId = dbUserId
                startTimestamp = 0L
                endTimestamp = 1_000L
                sampleRate = 130f
            }
        )
        // claims 3 samples, holds 2
        daoSession.polarEcgDataSampleDao.insert(PolarEcgDataSample(id, 0, 3, PolarEcgDataProvider.encode(intArrayOf(1000, -1000), 2)))
        assertArrayEquals(floatArrayOf(1f, -1f), provider.getSamples(provider.records.single()), 1e-6f)
    }
}
