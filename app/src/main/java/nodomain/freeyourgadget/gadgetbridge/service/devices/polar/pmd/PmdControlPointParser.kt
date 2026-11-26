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

import org.slf4j.LoggerFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** PMD control point status codes, as documented in Polar's online_measurement.pdf. */
enum class PmdStatus(val code: Int) {
    SUCCESS(0),
    INVALID_OP_CODE(1),
    INVALID_MEASUREMENT_TYPE(2),
    NOT_SUPPORTED(3),
    INVALID_LENGTH(4),
    INVALID_PARAMETER(5),
    ALREADY_IN_STATE(6),
    INVALID_RESOLUTION(7),
    INVALID_SAMPLE_RATE(8),
    INVALID_RANGE(9),
    INVALID_MTU(10),
    INVALID_NUMBER_OF_CHANNELS(11),
    INVALID_STATE(12),
    DEVICE_IN_CHARGER(13),
    DISK_FULL(14),

    /** Any other code, including the derived-measurement errors 15-18. See [PmdControlPointResponse.statusCode]. */
    UNKNOWN(-1);

    companion object {
        @JvmStatic
        fun fromCode(code: Int): PmdStatus = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/**
 * A control point indication `F0 <op> <type> <status> [more] [params...]`.
 *
 * [more] is only present on success; when true, the device sends another `F0` indication whose
 * bytes from index 5 continue [parameters]. Joining them is the caller's job.
 */
class PmdControlPointResponse(
    val opCode: Int,
    val measurementType: Int,
    val statusCode: Int,
    val more: Boolean,
    val parameters: ByteArray,
) {
    val status: PmdStatus get() = PmdStatus.fromCode(statusCode)
    val isSuccess: Boolean get() = statusCode == PmdStatus.SUCCESS.code
}

/** Settings offered by the sensor (GET response) or acknowledged on START. */
data class PmdSettings(
    val sampleRates: List<Int> = emptyList(),
    val resolutions: List<Int> = emptyList(),
    val ranges: List<Int> = emptyList(),
    val channels: List<Int> = emptyList(),
    /**
     * The FACTOR setting, if sent. It scales ACC, GYRO and MAG samples; ECG samples are
     * already microvolts, so for ECG it is only logged.
     */
    val factor: Float? = null,
)

object PmdControlPointParser {
    private val LOG = LoggerFactory.getLogger(PmdControlPointParser::class.java)

    @JvmStatic
    fun parseResponse(value: ByteArray): PmdControlPointResponse {
        if (value.size < 4) {
            throw PmdParseException("PMD control point response too short: ${value.size} bytes")
        }
        if ((value[0].toInt() and 0xFF) != PmdConstants.CONTROL_POINT_RESPONSE) {
            throw PmdParseException(String.format("Not a PMD control point response: first byte 0x%02x", value[0]))
        }
        val status = value[3].toInt() and 0xFF
        val hasMore = status == PmdStatus.SUCCESS.code && value.size >= 5
        return PmdControlPointResponse(
            opCode = value[1].toInt() and 0xFF,
            measurementType = value[2].toInt() and PmdConstants.MEASUREMENT_TYPE_MASK,
            statusCode = status,
            more = hasMore && value[4].toInt() != 0,
            parameters = value.copyOfRange(if (hasMore) 5 else 4, value.size),
        )
    }

    /**
     * Parses the settings TLV `[type][count][count x value]...`. The count is an element count,
     * so a type with no known width cannot be skipped: parsing stops there.
     */
    @JvmStatic
    fun parseSettings(parameters: ByteArray): PmdSettings {
        val buf = ByteBuffer.wrap(parameters).order(ByteOrder.LITTLE_ENDIAN)
        val sampleRates = ArrayList<Int>()
        val resolutions = ArrayList<Int>()
        val ranges = ArrayList<Int>()
        val channels = ArrayList<Int>()
        var factor: Float? = null

        while (buf.remaining() >= 2) {
            val type = buf.get().toInt() and 0xFF
            val count = buf.get().toInt() and 0xFF
            val width = PmdConstants.settingValueWidth(type)
            if (width == null) {
                LOG.warn("Unknown PMD setting type {}, ignoring the remaining {} bytes", type, buf.remaining())
                break
            }
            if (buf.remaining() < width * count) {
                throw PmdParseException("PMD setting type $type truncated: need ${width * count}, have ${buf.remaining()}")
            }
            repeat(count) {
                when (type) {
                    PmdConstants.SETTING_SAMPLE_RATE -> sampleRates.add(buf.short.toInt() and 0xFFFF)
                    PmdConstants.SETTING_RESOLUTION -> resolutions.add(buf.short.toInt() and 0xFFFF)
                    PmdConstants.SETTING_RANGE -> ranges.add(buf.short.toInt() and 0xFFFF)
                    PmdConstants.SETTING_CHANNELS -> channels.add(buf.get().toInt() and 0xFF)
                    PmdConstants.SETTING_FACTOR -> factor = buf.float
                    else -> buf.position(buf.position() + width)
                }
            }
        }
        return PmdSettings(sampleRates, resolutions, ranges, channels, factor)
    }
}
