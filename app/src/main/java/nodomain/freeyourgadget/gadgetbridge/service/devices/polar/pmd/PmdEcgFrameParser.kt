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

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * One PMD ECG data notification. The timestamp is ns since 2000-01-01T00:00:00Z and refers to
 * the **last** sample of the frame.
 *
 * The H10 resets its clock to 2019-01-01 after it shuts down, and only Polar's file-transfer
 * protocol can set it, so its timestamps are usually "time since wake-up". Anchor recordings to
 * the phone clock and use them only for the spacing between samples.
 */
data class PmdEcgFrame(
    val lastSampleTimestampNanosPolarEpoch: Long,
    val samplesMicroVolts: IntArray,
) {
    val lastSampleUnixMillis: Long get() = polarEpochNanosToUnixMillis(lastSampleTimestampNanosPolarEpoch)

    /** True if the sensor clock is within [toleranceMillis] (a day: absorbs local time) of [nowUnixMillis]. */
    @JvmOverloads
    fun isClockPlausible(nowUnixMillis: Long, toleranceMillis: Long = 24 * 60 * 60 * 1000L): Boolean =
        abs(lastSampleUnixMillis - nowUnixMillis) <= toleranceMillis

    override fun equals(other: Any?): Boolean =
        other is PmdEcgFrame &&
            lastSampleTimestampNanosPolarEpoch == other.lastSampleTimestampNanosPolarEpoch &&
            samplesMicroVolts.contentEquals(other.samplesMicroVolts)

    override fun hashCode(): Int =
        31 * lastSampleTimestampNanosPolarEpoch.hashCode() + samplesMicroVolts.contentHashCode()

    companion object {
        /** 2000-01-01T00:00:00Z minus 1970-01-01T00:00:00Z, in ns. */
        const val POLAR_EPOCH_UNIX_OFFSET_NANOS = 946_684_800_000_000_000L

        @JvmStatic
        fun polarEpochNanosToUnixMillis(nanos: Long): Long =
            Math.floorDiv(nanos + POLAR_EPOCH_UNIX_OFFSET_NANOS, 1_000_000L)
    }
}

/**
 * Parses PMD data notifications carrying ECG:
 *
 * | Offset | Size | Field |
 * |---|---|---|
 * | 0 | 1 | measurement type, 0x00 = ECG |
 * | 1 | 8 | uint64 LE timestamp of the last sample, ns since 2000-01-01T00:00:00Z |
 * | 9 | 1 | frame type, 0x00 = raw; bit 7 = delta-compressed |
 * | 10 | 3 x N | signed 24-bit LE samples in microvolts |
 *
 * Only frame type 0x00 (what the H10 sends) is supported; everything else is rejected.
 */
object PmdEcgFrameParser {
    const val HEADER_SIZE = 10
    const val SAMPLE_SIZE = 3

    @JvmStatic
    fun parse(value: ByteArray): PmdEcgFrame {
        if (value.size < HEADER_SIZE) {
            throw PmdParseException("PMD frame too short: ${value.size} bytes")
        }
        val measurementType = value[0].toInt() and PmdConstants.MEASUREMENT_TYPE_MASK
        if (measurementType != PmdConstants.MEASUREMENT_TYPE_ECG) {
            throw PmdParseException("Not an ECG frame: measurement type $measurementType")
        }
        val frameType = value[9].toInt() and 0xFF
        if (frameType and PmdConstants.FRAME_TYPE_COMPRESSED_FLAG != 0) {
            throw PmdParseException(String.format("Compressed ECG frame type 0x%02x is not supported", frameType))
        }
        if (frameType != PmdConstants.FRAME_TYPE_RAW_24BIT) {
            throw PmdParseException(String.format("Unsupported ECG frame type 0x%02x", frameType))
        }
        val payload = value.size - HEADER_SIZE
        if (payload % SAMPLE_SIZE != 0) {
            throw PmdParseException("ECG payload of $payload bytes is not a multiple of $SAMPLE_SIZE")
        }

        val timestamp = ByteBuffer.wrap(value, 1, 8).order(ByteOrder.LITTLE_ENDIAN).long
        val samples = IntArray(payload / SAMPLE_SIZE) { i ->
            val o = HEADER_SIZE + i * SAMPLE_SIZE
            // the top byte stays signed, which sign-extends the 24-bit two's complement value
            (value[o].toInt() and 0xFF) or
                ((value[o + 1].toInt() and 0xFF) shl 8) or
                (value[o + 2].toInt() shl 16)
        }
        return PmdEcgFrame(timestamp, samples)
    }
}
