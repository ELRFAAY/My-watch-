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

import java.util.UUID

/**
 * Constants and command builders for the Polar Measurement Data (PMD) service, implemented from
 * Polar's public `online_measurement.pdf` (polar-ble-sdk technical_documentation). All multi-byte
 * integers on the wire are little-endian.
 */
object PmdConstants {
    @JvmField
    val UUID_SERVICE_PMD: UUID = UUID.fromString("fb005c80-02e7-f387-1cad-8acd2d8df0c8")

    /** Control point: read (feature bitmask), write (commands), indicate (responses). */
    @JvmField
    val UUID_CHARACTERISTIC_PMD_CONTROL_POINT: UUID = UUID.fromString("fb005c81-02e7-f387-1cad-8acd2d8df0c8")

    /** Data: notify, one complete measurement frame per notification. */
    @JvmField
    val UUID_CHARACTERISTIC_PMD_DATA: UUID = UUID.fromString("fb005c82-02e7-f387-1cad-8acd2d8df0c8")

    // Control point op codes
    const val OP_GET_MEASUREMENT_SETTINGS = 0x01
    const val OP_REQUEST_MEASUREMENT_START = 0x02
    const val OP_STOP_MEASUREMENT = 0x03

    /** First byte of every control point indication that answers a command. */
    const val CONTROL_POINT_RESPONSE = 0xF0

    /** First byte of the plain control point read (feature bitmask follows). */
    const val CONTROL_POINT_FEATURES = 0x0F

    // Measurement types (low 6 bits; bit 7 selects offline recording, 0 = online streaming)
    const val MEASUREMENT_TYPE_ECG = 0x00
    const val MEASUREMENT_TYPE_MASK = 0x3F

    // Setting types used in the TLV of GET responses and START requests: [type][count][count x value]
    const val SETTING_SAMPLE_RATE = 0x00
    const val SETTING_RESOLUTION = 0x01
    const val SETTING_RANGE = 0x02
    const val SETTING_RANGE_MILLIUNIT = 0x03
    const val SETTING_CHANNELS = 0x04
    const val SETTING_FACTOR = 0x05
    const val SETTING_SECURITY = 0x06

    // ECG data frame
    const val FRAME_TYPE_RAW_24BIT = 0x00
    const val FRAME_TYPE_COMPRESSED_FLAG = 0x80

    /** Polar H10 ECG: the only rate and resolution the sensor offers. */
    const val H10_ECG_SAMPLE_RATE_HZ = 130
    const val H10_ECG_RESOLUTION_BITS = 14

    /** Width in bytes of one value of the given setting type, or null if the type is unknown. */
    @JvmStatic
    fun settingValueWidth(settingType: Int): Int? = when (settingType) {
        SETTING_SAMPLE_RATE, SETTING_RESOLUTION, SETTING_RANGE -> 2
        SETTING_RANGE_MILLIUNIT, SETTING_FACTOR -> 4
        SETTING_CHANNELS -> 1
        SETTING_SECURITY -> 16
        else -> null
    }

    @JvmStatic
    fun getSettingsCommand(measurementType: Int): ByteArray =
        byteArrayOf(OP_GET_MEASUREMENT_SETTINGS.toByte(), measurementType.toByte())

    /** Builds `02 <type> {<setting type> 01 <value LE>}...`, one value per setting. */
    @JvmStatic
    fun startCommand(measurementType: Int, settings: Map<Int, Int>): ByteArray {
        val out = ArrayList<Byte>()
        out.add(OP_REQUEST_MEASUREMENT_START.toByte())
        out.add(measurementType.toByte())
        for ((type, value) in settings) {
            val width = requireNotNull(settingValueWidth(type)) { "Unknown PMD setting type $type" }
            require(width <= 4) { "PMD setting type $type cannot be encoded from an Int" }
            out.add(type.toByte())
            out.add(1)
            for (i in 0 until width) {
                out.add((value ushr (8 * i)).toByte())
            }
        }
        return out.toByteArray()
    }

    /** `03 <type>`. While the link stays up, the H10 streams until this is sent. */
    @JvmStatic
    fun stopCommand(measurementType: Int): ByteArray =
        byteArrayOf(OP_STOP_MEASUREMENT.toByte(), measurementType.toByte())
}

/** Thrown when a PMD control point response or data frame is malformed or unsupported. */
class PmdParseException(message: String) : IllegalArgumentException(message)
