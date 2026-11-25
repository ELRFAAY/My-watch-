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

import android.content.SharedPreferences
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst
import nodomain.freeyourgadget.gadgetbridge.service.devices.qcy.QCYProtocol

/**
 * One filter band of a device equalizer curve.
 *
 * Unlike [QCYProtocol.EqBand] this type lives in the device package and is safe
 * to persist: it keeps the exact hundredths-of-a-dB gain and Q the earbuds use,
 * including bands outside the ten sliders exposed in the UI.
 */
data class QCYEqPoint(
    val frequency: Int,
    /** Gain in hundredths of a dB, exactly as stored by the firmware. */
    val gainHundredths: Int,
    /** Filter Q in hundredths. */
    val qHundredths: Int,
) {
    /** Rounded dB value, as shown by the sliders. */
    val gain: Int
        get() = Math.round(gainHundredths / 100.0).toInt()
}

/**
 * A complete equalizer curve as stored by the T13 ANC2.
 *
 * [masterGainHundredths] is the overall attenuation the official app sends
 * together with the curve. When null, Gadgetbridge computes it from the
 * strongest boost (as it does for its own presets).
 */
data class QCYEqCurve(
    val points: List<QCYEqPoint>,
    val masterGainHundredths: Int? = null,
) {
    /** One rounded dB gain per band of [QCY_EQ_BANDS], for the ten sliders. */
    fun gains(): List<Int> = QCY_EQ_BANDS.map { band ->
        points.firstOrNull { it.frequency == band.frequency }?.gain ?: 0
    }

    /**
     * Compares two curves for the purpose of picking the matching preset.
     * Flat/missing points are ignored, as the firmware drops them and sends
     * extra high-frequency bands (e.g. 21.6 kHz) that have no UI slider.
     */
    fun matches(other: QCYEqCurve): Boolean = audiblePoints() == other.audiblePoints()

    private fun audiblePoints(): Map<Int, Pair<Int, Int>> = points
        .filter { it.gainHundredths != 0 }
        .associate { it.frequency to (it.gainHundredths to it.qHundredths) }

    companion object {
        /** Builds a curve from one rounded dB gain per band of [QCY_EQ_BANDS]. */
        fun fromGains(gains: List<Int>): QCYEqCurve = QCYEqCurve(
            QCY_EQ_BANDS.mapIndexed { index, band ->
                QCYEqPoint(
                    frequency = band.frequency,
                    gainHundredths = gains.getOrElse(index) { 0 } * 100,
                    qHundredths = band.qHundredths,
                )
            }
        )
    }
}

/**
 * A custom equalizer curve saved by the user.
 *
 * The earbuds themselves only persist the *active* curve: vendor command
 * `0x20` can read/write that one profile and there is no command to enumerate
 * stored slots. The vendor app's saved custom curves are also written with an
 * id in 129..254 and their names are limited to five characters. Gadgetbridge
 * mirrors that model in the per-device preferences, which also means the
 * presets survive a reconnect and can be read back from the earbuds after they
 * were changed with the official app.
 */
data class QCYSavedEqPreset(
    val id: Int,
    val name: String,
    val curve: QCYEqCurve,
)

/** Persistence helpers for the custom equalizer preset library. */
object QCYEqPresetStore {
    /** Matches the vendor app, which limits preset names to five characters. */
    const val MAX_NAME_LENGTH = 5

    private const val VALUE_PREFIX = "saved_"
    private const val ENTRY_SEPARATOR = "|"
    private const val FIELD_SEPARATOR = ";"
    private const val POINT_SEPARATOR = ","
    private const val POINT_FIELD_SEPARATOR = ":"

    fun load(preferences: SharedPreferences): List<QCYSavedEqPreset> =
        parse(preferences.getString(DeviceSettingsPreferenceConst.PREF_QCY_EQ_SAVED_PRESETS, null))

    fun store(preferences: SharedPreferences, presets: List<QCYSavedEqPreset>) {
        preferences.edit()
            .putString(DeviceSettingsPreferenceConst.PREF_QCY_EQ_SAVED_PRESETS, encode(presets))
            .apply()
    }

    /** The preference value used for a saved preset in the preset list. */
    fun valueFor(id: Int): String = "$VALUE_PREFIX$id"

    /** Parses a stored preset preference value back into its id, or null. */
    fun idForValue(value: String?): Int? {
        if (value == null || !value.startsWith(VALUE_PREFIX)) {
            return null
        }
        return value.removePrefix(VALUE_PREFIX).toIntOrNull()
            ?.takeIf { it in QCYProtocol.EQ_SAVE_INDEX_SAVED_FIRST..QCYProtocol.EQ_SAVE_INDEX_SAVED_LAST }
    }

    fun find(value: String?, presets: List<QCYSavedEqPreset>): QCYSavedEqPreset? {
        val id = idForValue(value) ?: return null
        return presets.firstOrNull { it.id == id }
    }

    /**
     * Adds [name] or overwrites the saved preset with the same name. Returns
     * the updated list and the preset, or null when all slots are used.
     */
    fun upsert(
        presets: List<QCYSavedEqPreset>,
        name: String,
        curve: QCYEqCurve,
    ): Pair<List<QCYSavedEqPreset>, QCYSavedEqPreset>? {
        val cleanName = sanitizeName(name)
        if (cleanName.isEmpty()) {
            return null
        }
        val existing = presets.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
        if (existing != null) {
            val updated = presets.map { if (it.id == existing.id) existing.copy(name = cleanName, curve = curve) else it }
            return updated to updated.first { it.id == existing.id }
        }
        val id = nextId(presets) ?: return null
        val preset = QCYSavedEqPreset(id, cleanName, curve)
        return (presets + preset) to preset
    }

    /** Removes the preset with [id]; returns the remaining presets. */
    fun remove(presets: List<QCYSavedEqPreset>, id: Int): List<QCYSavedEqPreset> =
        presets.filterNot { it.id == id }

    /** Sanitises a user-entered name to the five characters the official app allows. */
    fun sanitizeName(raw: String): String = raw
        .trim()
        .map { if (it.isISOControl() || it in "|;,:") ' ' else it }
        .joinToString("")
        .replace(Regex("\\s+"), " ")
        .take(MAX_NAME_LENGTH)
        .trim()

    fun encode(presets: List<QCYSavedEqPreset>): String = presets.joinToString(ENTRY_SEPARATOR) { preset ->
        // id;name;masterGain;freq:gain:q,freq:gain:q,...
        preset.id.toString() + FIELD_SEPARATOR +
            preset.name + FIELD_SEPARATOR +
            (preset.curve.masterGainHundredths?.toString() ?: "") + FIELD_SEPARATOR +
            preset.curve.points.joinToString(POINT_SEPARATOR) {
                "${it.frequency}$POINT_FIELD_SEPARATOR${it.gainHundredths}$POINT_FIELD_SEPARATOR${it.qHundredths}"
            }
    }

    fun parse(value: String?): List<QCYSavedEqPreset> {
        if (value.isNullOrEmpty()) {
            return emptyList()
        }
        return value.split(ENTRY_SEPARATOR).mapNotNull { entry ->
            val fields = entry.split(FIELD_SEPARATOR)
            if (fields.size < 4) {
                return@mapNotNull null
            }
            val id = fields[0].toIntOrNull()
                ?.takeIf { it in QCYProtocol.EQ_SAVE_INDEX_SAVED_FIRST..QCYProtocol.EQ_SAVE_INDEX_SAVED_LAST }
                ?: return@mapNotNull null
            val name = sanitizeName(fields[1])
            if (name.isEmpty()) {
                return@mapNotNull null
            }
            val masterGain = fields[2].toIntOrNull()
            val points = fields[3].split(POINT_SEPARATOR).mapNotNull { point ->
                val parts = point.split(POINT_FIELD_SEPARATOR)
                if (parts.size != 3) {
                    return@mapNotNull null
                }
                val frequency = parts[0].toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                val gain = parts[1].toIntOrNull() ?: return@mapNotNull null
                val q = parts[2].toIntOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null
                QCYEqPoint(frequency, gain, q)
            }
            if (points.isEmpty()) {
                return@mapNotNull null
            }
            QCYSavedEqPreset(id, name, QCYEqCurve(points, masterGain))
        }
    }

    private fun nextId(presets: List<QCYSavedEqPreset>): Int? {
        val used = presets.map { it.id }.toSet()
        return (QCYProtocol.EQ_SAVE_INDEX_SAVED_FIRST..QCYProtocol.EQ_SAVE_INDEX_SAVED_LAST)
            .firstOrNull { it !in used }
    }
}
