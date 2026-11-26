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

import nodomain.freeyourgadget.gadgetbridge.devices.polar.PolarEcgDataProvider
import nodomain.freeyourgadget.gadgetbridge.test.TestBase
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** 2019-01-01T00:00:00Z in Polar-epoch ns, where the H10 clock restarts after shutdown. */
private const val CLOCK_RESET_NANOS = 599_616_000_000_000_000L

class PmdEcgRecorderTest : TestBase() {
    private val device by lazy { createDummyGDevice("AA:BB:CC:DD:EE:20") }
    private val transport = FakeTransport()
    private var now = 1_800_000_000_000L
    private val recorder by lazy { PmdEcgRecorder(device, transport, { now }) }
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
    fun fullHandshakeRecordsAndStops() {
        assertTrue(recorder.start())
        assertEquals("01 00", transport.lastWrite())

        // settings reply of online_measurement.pdf v1.0 (Aug 2024), Figure 2, p. 13
        recorder.onControlPoint(hex("F0 01 00 00 00 00 01 82 00 01 01 0E 00"))
        assertEquals("02 00 00 01 82 00 01 01 0E 00", transport.lastWrite())
        assertEquals(PmdEcgRecorder.State.STARTING, recorder.state)

        // start acknowledgement as observed on an H10, firmware 5.0.0
        recorder.onControlPoint(hex("F0 02 00 00 00"))
        assertEquals(PmdEcgRecorder.State.STREAMING, recorder.state)

        // 20 frames of 73 samples; sensor clock at its 2019 reset value, 73/130 s apart
        val t0 = CLOCK_RESET_NANOS + 5_000_000_000L
        val frameNanos = 73 * 1_000_000_000L / 130
        for (f in 0 until 20) {
            recorder.onData(frame(t0 + f * frameNanos, IntArray(73) { if (it == 0) 1000 else -250 }))
        }

        recorder.stop("test")
        assertEquals("03 00", transport.lastWrite())
        assertEquals(PmdEcgRecorder.State.IDLE, recorder.state)
        assertNull(transport.stoppedError)
        stored()

        val record = provider.records.single()
        assertEquals(now - Math.round(72 * 1000.0 / 130), record.startTimestamp)
        assertEquals(now + 19 * frameNanos / 1_000_000, record.endTimestamp)
        assertEquals(130f, record.sampleRateHz, 0.01f)
        val values = provider.getSamples(record)
        assertEquals(20 * 73, values.size)
        assertEquals(1.0f, values[0], 1e-6f)
        assertEquals(-0.25f, values[1], 1e-6f)
        assertEquals(1.0f, values[73], 1e-6f)

        // a frame still in flight after the stop sends no second stop
        val writes = transport.writes.size
        now += 5_000
        recorder.onData(frame(t0 + 20 * frameNanos, IntArray(73)))
        assertEquals(writes, transport.writes.size)
    }

    @Test
    fun framesNeverWaitForTheDatabase() {
        // another thread holds the write lock, as the detail view or a sync can
        val locked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = thread {
            app.databaseManager.acquireWrite().use {
                locked.countDown()
                release.await()
            }
        }
        locked.await()

        val begin = System.nanoTime()
        streaming()
        for (f in 0 until 20) {
            recorder.onData(frame(CLOCK_RESET_NANOS + f * 561_538_461L, IntArray(73) { f }))
        }
        recorder.stop("test")
        // touching the database on this thread would wait for the lock (up to 30 s)
        assertTrue("frames and stop returned without the lock", System.nanoTime() - begin < 10_000_000_000L)
        assertNull(transport.stoppedError)

        release.countDown()
        holder.join()
        stored()
        // 1460 samples: 11 full chunks while streaming, the last 30 written by the close
        val chunks = daoSession.polarEcgDataSampleDao.loadAll()
        assertEquals(12, chunks.size)
        assertEquals(30, chunks.maxByOrNull { it.firstSampleIndex }!!.sampleCount)
        assertEquals(20 * 73, provider.getSamples(provider.records.single()).size)
        assertNotNull(daoSession.polarEcgSummarySampleDao.loadAll().single().endTimestamp)
    }

    @Test
    fun fallsBackToOfferedSettings() {
        recorder.start()
        recorder.onControlPoint(hex("F0 01 00 00 00 00 01 FA 00 01 01 10 00"))
        assertEquals("02 00 00 01 FA 00 01 01 10 00", transport.lastWrite())
    }

    @Test
    fun rejectedStartEndsWithError() {
        recorder.start()
        recorder.onControlPoint(hex("F0 01 00 00 00 00 01 82 00 01 01 0E 00"))
        recorder.onControlPoint(hex("F0 02 00 03"))
        assertEquals(PmdEcgRecorder.State.IDLE, recorder.state)
        assertNotNull(transport.stoppedError)
        stored()
        assertTrue(provider.records.isEmpty())
    }

    @Test
    fun sensorInitiatedStopClosesRecording() {
        streaming()
        recorder.onData(frame(CLOCK_RESET_NANOS, IntArray(10) { 5 }))
        recorder.onControlPoint(hex("01 00"))
        assertEquals(PmdEcgRecorder.State.IDLE, recorder.state)
        assertNotNull(transport.stoppedError)
        stored()
        assertNotNull(daoSession.polarEcgSummarySampleDao.loadAll().single().endTimestamp)
    }

    @Test
    fun disconnectClosesWithoutWriting() {
        streaming()
        recorder.onData(frame(CLOCK_RESET_NANOS, IntArray(10) { 5 }))
        val writes = transport.writes.size
        recorder.onDisconnected("test")
        assertEquals(writes, transport.writes.size)
        assertFalse(recorder.isActive)
        stored()
        assertNotNull(daoSession.polarEcgSummarySampleDao.loadAll().single().endTimestamp)
    }

    @Test
    fun strayDataWhileIdleSendsOneStop() {
        recorder.onData(frame(CLOCK_RESET_NANOS, IntArray(10) { 5 }))
        recorder.onData(frame(CLOCK_RESET_NANOS + 1, IntArray(10) { 5 }))
        assertEquals(listOf("03 00"), transport.writes)
        stored()
        assertTrue(provider.records.isEmpty())
    }

    @Test
    fun badFramesAndEchoesAreIgnored() {
        streaming()
        recorder.onControlPoint(hex("0F 05 00"))
        recorder.onData(hex("00 01 02"))
        recorder.onData(frame(CLOCK_RESET_NANOS, IntArray(3) { 1 }, frameType = 0x80))
        assertEquals(PmdEcgRecorder.State.STREAMING, recorder.state)
        stored()
        assertTrue("no recording without a valid frame", provider.records.isEmpty())
    }

    @Test
    fun zeroRateRejected() {
        recorder.start()
        recorder.onControlPoint(hex("F0 01 00 00 00 00 01 00 00 01 01 0E 00"))
        assertEquals(PmdEcgRecorder.State.IDLE, recorder.state)
        assertEquals("no START for a 0 Hz rate", listOf("01 00"), transport.writes)
        assertNotNull(transport.stoppedError)
    }

    @Test
    fun settingsSplitOverTwoIndicationsAreJoined() {
        recorder.start()
        recorder.onControlPoint(hex("F0 01 00 00 01 00 01 FA 00"))
        assertEquals(PmdEcgRecorder.State.GETTING_SETTINGS, recorder.state)
        recorder.onControlPoint(hex("F0 01 00 00 00 01 01 10 00"))
        assertEquals("02 00 00 01 FA 00 01 01 10 00", transport.lastWrite())
    }

    @Test
    fun deviceStopForOtherTypeIgnored() {
        streaming()
        recorder.onControlPoint(hex("01 02"))
        assertEquals(PmdEcgRecorder.State.STREAMING, recorder.state)
        recorder.onControlPoint(hex("01 02 00"))
        assertEquals(PmdEcgRecorder.State.IDLE, recorder.state)
    }

    @Test
    fun timeoutAfterAckWithoutFramesFails() {
        streaming()
        recorder.onData(hex("00 01 02"))
        recorder.onStartTimeout()
        assertEquals(PmdEcgRecorder.State.IDLE, recorder.state)
        assertEquals("03 00", transport.lastWrite())
        assertNotNull(transport.stoppedError)
    }

    @Test
    fun timeoutAfterFramesDoesNothing() {
        streaming()
        recorder.onData(frame(CLOCK_RESET_NANOS, IntArray(10) { 5 }))
        recorder.onStartTimeout()
        assertEquals(PmdEcgRecorder.State.STREAMING, recorder.state)
    }

    @Test
    fun persistentBadFramesStopRecording() {
        streaming()
        repeat(PmdEcgRecorder.MAX_CONSECUTIVE_BAD_FRAMES - 1) { recorder.onData(hex("00 01 02")) }
        recorder.onData(frame(CLOCK_RESET_NANOS, IntArray(10) { 5 }))
        repeat(PmdEcgRecorder.MAX_CONSECUTIVE_BAD_FRAMES - 1) { recorder.onData(hex("00 01 02")) }
        assertEquals("a good frame resets the count", PmdEcgRecorder.State.STREAMING, recorder.state)
        recorder.onData(hex("00 01 02"))
        assertEquals(PmdEcgRecorder.State.IDLE, recorder.state)
        assertEquals("03 00", transport.lastWrite())
        assertNotNull(transport.stoppedError)
    }

    @Test
    fun forwardClockJumpReanchors() {
        streaming()
        val frameNanos = 73 * 1_000_000_000L / 130
        for (f in 0 until 12) {
            recorder.onData(frame(CLOCK_RESET_NANOS + f * frameNanos, IntArray(73)))
        }
        // the sensor clock jumps an hour ahead: not a gap, and the timeline stays continuous
        val jumped = CLOCK_RESET_NANOS + 3_600_000_000_000L
        for (f in 0 until 12) {
            recorder.onData(frame(jumped + f * frameNanos, IntArray(73)))
        }
        recorder.stop("test")
        stored()
        val summary = daoSession.polarEcgSummarySampleDao.loadAll().single()
        assertEquals(0, summary.gapCount)
        assertNull("no measured rate across a clock jump", summary.measuredSampleRate)
        assertEquals(now + 11 * frameNanos / 1_000_000 + Math.round(73 * 1000.0 / 130) + 11 * frameNanos / 1_000_000, summary.endTimestamp)
    }

    @Test
    fun backwardClockJumpKeepsEndAdvancing() {
        streaming()
        val frameNanos = 73 * 1_000_000_000L / 130
        val t0 = CLOCK_RESET_NANOS + 3_600_000_000_000L
        for (f in 0 until 5) {
            recorder.onData(frame(t0 + f * frameNanos, IntArray(73)))
        }
        val beforeJump = now + 4 * frameNanos / 1_000_000
        for (f in 0 until 5) {
            recorder.onData(frame(CLOCK_RESET_NANOS + f * frameNanos, IntArray(73)))
        }
        recorder.stop("test")
        stored()
        val summary = daoSession.polarEcgSummarySampleDao.loadAll().single()
        assertEquals(beforeJump + Math.round(73 * 1000.0 / 130) + 4 * frameNanos / 1_000_000, summary.endTimestamp)
        assertEquals(0, summary.gapCount)
    }

    @Test
    fun rollOverAfterMaxChunks() {
        val small = PmdEcgRecorder(device, transport, { now }, 2)
        small.start()
        small.onControlPoint(hex("F0 01 00 00 00 00 01 82 00 01 01 0E 00"))
        small.onControlPoint(hex("F0 02 00 00 00"))
        val frameNanos = 73 * 1_000_000_000L / 130
        // 6 frames of 73 = 438 samples: a full record of 2 chunks (260), then 178
        for (f in 0 until 6) {
            small.onData(frame(CLOCK_RESET_NANOS + f * frameNanos, IntArray(73) { f * 73 + it }))
        }
        small.stop("test")
        stored()

        val records = provider.records.sortedBy { it.startTimestamp }
        assertEquals(2, records.size)
        val first = provider.getSamples(records[0])
        val second = provider.getSamples(records[1])
        assertEquals(2 * EcgRecordingSession.CHUNK_SAMPLES, first.size)
        assertEquals(438 - first.size, second.size)
        assertArrayEquals("no sample lost or repeated", FloatArray(438) { it / 1000f }, first + second, 1e-6f)
        // the second record continues at the sample cadence
        assertEquals(records[0].startTimestamp + Math.round(first.size * 1000.0 / 130), records[1].startTimestamp)
        assertTrue(records[0].endTimestamp < records[1].startTimestamp)
    }

    @Test
    fun strayStopWaitsForFramesInFlight() {
        streaming()
        recorder.onData(frame(CLOCK_RESET_NANOS, IntArray(10) { 5 }))
        recorder.onDisconnected("test")
        val writes = transport.writes.size
        recorder.onData(frame(CLOCK_RESET_NANOS + 1, IntArray(10) { 5 }))
        assertEquals("within a second of the end", writes, transport.writes.size)
        now += 2_000
        recorder.onData(frame(CLOCK_RESET_NANOS + 2, IntArray(10) { 5 }))
        assertEquals("03 00", transport.lastWrite())
    }

    @Test
    fun timeoutWithoutDataFails() {
        recorder.start()
        recorder.onStartTimeout()
        assertEquals(PmdEcgRecorder.State.IDLE, recorder.state)
        assertEquals("03 00", transport.lastWrite())
        assertNotNull(transport.stoppedError)
    }

    private fun streaming() {
        recorder.start()
        recorder.onControlPoint(hex("F0 01 00 00 00 00 01 82 00 01 01 0E 00"))
        recorder.onControlPoint(hex("F0 02 00 00 00"))
    }

    private fun frame(lastSampleNanos: Long, samples: IntArray, frameType: Int = 0): ByteArray {
        val out = ByteArray(10 + samples.size * 3)
        for (i in 0 until 8) {
            out[1 + i] = (lastSampleNanos ushr (8 * i)).toByte()
        }
        out[9] = frameType.toByte()
        samples.forEachIndexed { i, v ->
            out[10 + 3 * i] = v.toByte()
            out[11 + 3 * i] = (v shr 8).toByte()
            out[12 + 3 * i] = (v shr 16).toByte()
        }
        return out
    }

    private fun hex(s: String) = s.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    private class FakeTransport : PmdEcgRecorder.Transport {
        val writes = ArrayList<String>()
        var stoppedError: String? = null

        fun lastWrite() = writes.last()

        override fun writeControlPoint(command: ByteArray, taskName: String) {
            writes.add(command.joinToString(" ") { String.format("%02X", it) })
        }

        override fun onRecordingStopped(error: String?) {
            stoppedError = error
        }
    }
}
