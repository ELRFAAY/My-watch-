/*  Copyright (C) 2026 jfq <is73lbtvl@mozmail.com>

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
package nodomain.freeyourgadget.gadgetbridge.devices.qcy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QCYEqPresetsTest {

    private fun curve(vararg points: QCYEqPoint, master: Int? = null): QCYEqCurve =
        QCYEqCurve(points.toList(), master)

    @Test
    fun curveGainsFollowBandTable() {
        val c = curve(
            QCYEqPoint(30, -150, 100),
            QCYEqPoint(60, 100, 100),
            QCYEqPoint(200, -550, 150),
            QCYEqPoint(2600, 370, 70),
        )
        assertEquals(listOf(-1, 1, -5, 0, 0, 0, 4, 0, 0, 0), c.gains())
    }

    @Test
    fun curveMatchesIgnoresFlatBandsAndMaster() {
        val withExtras = curve(
            QCYEqPoint(60, 100, 30),
            QCYEqPoint(200, -450, 150),
            QCYEqPoint(21600, 0, 70),
            master = -480,
        )
        val withoutExtras = curve(
            QCYEqPoint(60, 100, 30),
            QCYEqPoint(200, -450, 150),
            master = -123,
        )
        assertTrue(withExtras.matches(withoutExtras))
        assertFalse(withExtras.matches(curve(QCYEqPoint(60, 100, 30))))
    }

    @Test
    fun storeRoundTripsExactCurve() {
        val presets = listOf(
            QCYSavedEqPreset(129, "My EQ", curve(QCYEqPoint(60, 550, 30), QCYEqPoint(200, -450, 150), master = -480)),
            QCYSavedEqPreset(130, "Bass", curve(QCYEqPoint(30, 300, 100), master = -300)),
        )
        val decoded = QCYEqPresetStore.parse(QCYEqPresetStore.encode(presets))
        assertEquals(presets, decoded)
    }

    @Test
    fun storeRejectsInvalidEntries() {
        assertTrue(QCYEqPresetStore.parse(null).isEmpty())
        assertTrue(QCYEqPresetStore.parse("").isEmpty())
        // Out-of-range id, empty name, malformed points
        assertTrue(QCYEqPresetStore.parse("128;name;;60:100:30").isEmpty())
        assertTrue(QCYEqPresetStore.parse("129;;;-480;60:100:30").isEmpty())
        assertTrue(QCYEqPresetStore.parse("129;name;;bad").isEmpty())
    }

    @Test
    fun upsertAllocatesIdsAndOverwritesSameName() {
        val first = QCYEqPresetStore.upsert(emptyList(), "Bass", curve(QCYEqPoint(60, 100, 30)))!!
        assertEquals(129, first.second.id)

        val second = QCYEqPresetStore.upsert(first.first, "Treble", curve(QCYEqPoint(6500, 200, 70)))!!
        assertEquals(130, second.second.id)

        val replacement = curve(QCYEqPoint(60, 500, 30))
        val third = QCYEqPresetStore.upsert(second.first, "bass", replacement)!!
        assertEquals(2, third.first.size)
        assertEquals(129, third.second.id)
        assertEquals(replacement, third.first.first { it.id == 129 }.curve)
    }

    @Test
    fun sanitizeNameMatchesOfficialFiveCharacterLimit() {
        assertEquals("My EQ", QCYEqPresetStore.sanitizeName("  My EQ  "))
        assertEquals("ABCDE", QCYEqPresetStore.sanitizeName("ABCDEFG"))
        assertEquals("A B C", QCYEqPresetStore.sanitizeName("A|B|C"))
        assertEquals("", QCYEqPresetStore.sanitizeName("   "))
    }

    @Test
    fun presetValuesAreParsedOnlyInSavedRange() {
        assertEquals(129, QCYEqPresetStore.idForValue("saved_129"))
        assertEquals(254, QCYEqPresetStore.idForValue("saved_254"))
        assertNull(QCYEqPresetStore.idForValue("saved_128"))
        assertNull(QCYEqPresetStore.idForValue("factory"))
        assertNull(QCYEqPresetStore.idForValue(null))
    }

    @Test
    fun removeDeletesOnlyTheRequestedSlot() {
        val presets = listOf(
            QCYSavedEqPreset(129, "One", curve(QCYEqPoint(60, 100, 30))),
            QCYSavedEqPreset(130, "Two", curve(QCYEqPoint(200, 100, 150))),
        )
        assertEquals(listOf(130), QCYEqPresetStore.remove(presets, 129).map { it.id })
    }
}
