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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PmdControlPointParserTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test
    fun h10EcgStartCommand() {
        assertArrayEquals(
            bytes(0x02, 0x00, 0x00, 0x01, 0x82, 0x00, 0x01, 0x01, 0x0E, 0x00),
            PmdConstants.startCommand(
                PmdConstants.MEASUREMENT_TYPE_ECG,
                linkedMapOf(
                    PmdConstants.SETTING_SAMPLE_RATE to PmdConstants.H10_ECG_SAMPLE_RATE_HZ,
                    PmdConstants.SETTING_RESOLUTION to PmdConstants.H10_ECG_RESOLUTION_BITS,
                )
            )
        )
    }

    @Test
    fun stopAndGetSettingsCommands() {
        assertArrayEquals(bytes(0x03, 0x00), PmdConstants.stopCommand(PmdConstants.MEASUREMENT_TYPE_ECG))
        assertArrayEquals(bytes(0x01, 0x00), PmdConstants.getSettingsCommand(PmdConstants.MEASUREMENT_TYPE_ECG))
    }

    /** The ECG settings reply of online_measurement.pdf v1.0 (Aug 2024), Figure 2, p. 13. */
    @Test
    fun ecgGetSettingsReply() {
        val response = PmdControlPointParser.parseResponse(
            bytes(0xF0, 0x01, 0x00, 0x00, 0x00, 0x00, 0x01, 0x82, 0x00, 0x01, 0x01, 0x0E, 0x00)
        )
        assertEquals(PmdConstants.OP_GET_MEASUREMENT_SETTINGS, response.opCode)
        assertEquals(PmdConstants.MEASUREMENT_TYPE_ECG, response.measurementType)
        assertEquals(PmdStatus.SUCCESS, response.status)
        assertFalse(response.more)

        val settings = PmdControlPointParser.parseSettings(response.parameters)
        assertEquals(listOf(130), settings.sampleRates)
        assertEquals(listOf(14), settings.resolutions)
        assertNull(settings.factor)
    }

    @Test
    fun startAcknowledged() {
        // observed on an H10, firmware 5.0.0
        val response = PmdControlPointParser.parseResponse(bytes(0xF0, 0x02, 0x00, 0x00, 0x00))
        assertEquals(PmdConstants.OP_REQUEST_MEASUREMENT_START, response.opCode)
        assertTrue(response.isSuccess)
        assertFalse(response.more)
        assertEquals(0, response.parameters.size)
    }

    @Test
    fun errorStatus() {
        val response = PmdControlPointParser.parseResponse(bytes(0xF0, 0x02, 0x00, 0x06))
        assertEquals(PmdStatus.ALREADY_IN_STATE, response.status)
        assertFalse(response.isSuccess)
        assertEquals(0, response.parameters.size)
        assertEquals(PmdStatus.UNKNOWN, PmdControlPointParser.parseResponse(bytes(0xF0, 0x02, 0x00, 0x11)).status)
    }

    @Test
    fun moreFlagAndTrailingBytes() {
        val response = PmdControlPointParser.parseResponse(bytes(0xF0, 0x02, 0x02, 0x00, 0x01, 0x01))
        assertTrue(response.isSuccess)
        assertTrue(response.more)
        assertArrayEquals(bytes(0x01), response.parameters)
    }

    @Test
    fun skipsKnownUnusedAndStopsAtUnknownSettingTypes() {
        val settings = PmdControlPointParser.parseSettings(
            bytes(
                0x04, 0x02, 0x01, 0x03, // CHANNELS x2
                0x05, 0x01, 0x00, 0x00, 0x80, 0x3F, // FACTOR 1.0f
                0x00, 0x02, 0x82, 0x00, 0x00, 0x01, // SAMPLE_RATE 130, 256
                0x7E, 0x01, 0xAA, 0xBB, // unknown type, unknown width
                0x01, 0x01, 0x0E, 0x00, // never reached
            )
        )
        assertEquals(listOf(1, 3), settings.channels)
        assertEquals(1.0f, settings.factor!!, 0f)
        assertEquals(listOf(130, 256), settings.sampleRates)
        assertEquals(emptyList<Int>(), settings.resolutions)
    }

    @Test(expected = PmdParseException::class)
    fun rejectsTruncatedSetting() {
        PmdControlPointParser.parseSettings(bytes(0x00, 0x02, 0x82, 0x00))
    }

    @Test(expected = PmdParseException::class)
    fun rejectsNonResponse() {
        PmdControlPointParser.parseResponse(bytes(0x0F, 0x05, 0x00, 0x00))
    }

    @Test(expected = PmdParseException::class)
    fun rejectsShortResponse() {
        PmdControlPointParser.parseResponse(bytes(0xF0, 0x01, 0x00))
    }
}
