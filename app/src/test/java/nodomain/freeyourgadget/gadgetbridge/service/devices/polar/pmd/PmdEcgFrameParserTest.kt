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

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** 2019-01-01T00:00:00Z in Polar-epoch ns, where the H10 clock restarts after shutdown. */
private const val CLOCK_RESET_NANOS = 599_616_000_000_000_000L

class PmdEcgFrameParserTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    private fun header(timestamp: Long, frameType: Int = 0x00, measurementType: Int = 0x00): ByteArray {
        val h = ByteArray(PmdEcgFrameParser.HEADER_SIZE)
        h[0] = measurementType.toByte()
        for (i in 0 until 8) h[1 + i] = (timestamp ushr (8 * i)).toByte()
        h[9] = frameType.toByte()
        return h
    }

    private fun encode(samples: IntArray): ByteArray {
        val out = ByteArray(samples.size * 3)
        samples.forEachIndexed { i, s ->
            out[3 * i] = s.toByte()
            out[3 * i + 1] = (s shr 8).toByte()
            out[3 * i + 2] = (s shr 16).toByte()
        }
        return out
    }

    @Test
    fun capturedFrame() {
        // H10 capture published in dont-hold-your-breath (MIT), first samples only:
        // https://github.com/kieranabrennan/dont-hold-your-breath/blob/0bf570ffdc7db09d0fb075d3f1e4c8dcc5cb9623/PolarH10.py
        val frame = PmdEcgFrameParser.parse(
            bytes(
                0x00, 0xEA, 0x1C, 0xAC, 0xCC, 0x99, 0x43, 0x52, 0x08, 0x00,
                0x68, 0x00, 0x00, 0x58, 0x00, 0x00, 0x46, 0x00, 0x00, 0x3D, 0x00, 0x00,
            )
        )
        assertEquals(599_616_028_236_586_218L, frame.lastSampleTimestampNanosPolarEpoch)
        assertArrayEquals(intArrayOf(104, 88, 70, 61), frame.samplesMicroVolts)
        assertEquals(Instant.parse("2019-01-01T00:00:28.236Z").toEpochMilli(), frame.lastSampleUnixMillis)
        // sensor clock is at its reset default, not wall-clock time
        assertFalse(frame.isClockPlausible(Instant.parse("2026-11-11T12:00:00Z").toEpochMilli()))
    }

    @Test
    fun signExtension() {
        val frame = PmdEcgFrameParser.parse(
            header(0) + bytes(0xFF, 0xFF, 0xFF, 0x00, 0x00, 0x80, 0xFF, 0xFF, 0x7F, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00)
        )
        assertArrayEquals(intArrayOf(-1, -8_388_608, 8_388_607, 0, 1), frame.samplesMicroVolts)
    }

    @Test
    fun fullFrameRoundTrip() {
        val samples = IntArray(73) { i -> (i - 36) * 113_000 + (if (i % 2 == 0) -7 else 7) }
        val value = header(599_616_028_236_586_218L) + encode(samples)
        assertEquals(229, value.size)
        val frame = PmdEcgFrameParser.parse(value)
        assertArrayEquals(samples, frame.samplesMicroVolts)
        assertEquals(PmdEcgFrame(599_616_028_236_586_218L, samples), frame)
    }

    @Test
    fun emptyFrameIsAccepted() {
        val frame = PmdEcgFrameParser.parse(header(5))
        assertEquals(0, frame.samplesMicroVolts.size)
    }

    @Test(expected = PmdParseException::class)
    fun rejectsWrongMeasurementType() {
        PmdEcgFrameParser.parse(header(0, measurementType = 0x02) + bytes(1, 0, 0))
    }

    @Test(expected = PmdParseException::class)
    fun rejectsCompressedFrame() {
        PmdEcgFrameParser.parse(header(0, frameType = 0x80) + bytes(1, 0, 0))
    }

    @Test(expected = PmdParseException::class)
    fun rejectsOtherFrameType() {
        PmdEcgFrameParser.parse(header(0, frameType = 0x01) + bytes(1, 0, 0))
    }

    @Test(expected = PmdParseException::class)
    fun rejectsBadLength() {
        PmdEcgFrameParser.parse(header(0) + bytes(1, 0, 0, 2))
    }

    @Test(expected = PmdParseException::class)
    fun rejectsShortHeader() {
        PmdEcgFrameParser.parse(bytes(0, 1, 2, 3, 4, 5, 6, 7, 8))
    }

    @Test
    fun clockPlausibility() {
        val now = Instant.parse("2026-11-11T12:00:00Z").toEpochMilli()
        val nowPolarNanos = (now * 1_000_000L) - PmdEcgFrame.POLAR_EPOCH_UNIX_OFFSET_NANOS
        assertTrue(PmdEcgFrame(nowPolarNanos, IntArray(0)).isClockPlausible(now))
        assertFalse(PmdEcgFrame(CLOCK_RESET_NANOS, IntArray(0)).isClockPlausible(now))
        assertEquals(
            Instant.parse("2019-01-01T00:00:00Z").toEpochMilli(),
            PmdEcgFrame.polarEpochNanosToUnixMillis(CLOCK_RESET_NANOS)
        )
    }
}
