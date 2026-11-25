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

import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.dsl.LabeledEntry
import nodomain.freeyourgadget.gadgetbridge.service.devices.qcy.QCYProtocol

/**
 * ANC modes as written to ADV attribute 11 (`ANC_VOICE`) by the official QCY
 * app on the T13 ANC2: 1 = ANC, 2 = off/standard, 3 = transparency.
 *
 * This differs from JieLi's generic `SYS_INFO_ATTR_CURRENT_NOISE_MODE` mapping
 * (0/1/2), which this firmware does not use.
 */
enum class QCYAncMode(
    val code: Int,
    override val label: Int,
) : LabeledEntry {
    OFF(2, R.string.off),
    ANC(1, R.string.prefs_active_noise_cancelling),
    TRANSPARENCY(3, R.string.prefs_active_noise_cancelling_transparency),
    ;

    companion object {
        fun fromCode(code: Int): QCYAncMode =
            fromCodeOrNull(code) ?: OFF

        fun fromCodeOrNull(code: Int): QCYAncMode? =
            entries.find { it.code == (code and 0xFF) }

        fun fromPreference(value: String?): QCYAncMode =
            entries.find { it.name.equals(value, ignoreCase = true) } ?: OFF
    }
}

/**
 * Functions that can be assigned to a touch gesture.
 *
 * The IDs are the key-function values the T13 ANC2 firmware implements in
 * ADV attribute 2, verified on the device:
 * - 10 cycles the ANC modes
 * - 11/12/13 have no effect when assigned
 * - there is no transparency-only or EQ touch function on this model
 */
enum class QCYKeyAction(
    val code: Int,
    override val label: Int,
) : LabeledEntry {
    NONE(0, R.string.none),
    PLAY_PAUSE(1, R.string.moondrop_touch_action_play_pause),
    PREVIOUS(2, R.string.pref_media_previous),
    NEXT(3, R.string.pref_media_next),
    VOICE_ASSISTANT(4, R.string.pref_title_touch_voice_assistant),
    VOLUME_UP(5, R.string.pref_media_volumeup),
    VOLUME_DOWN(6, R.string.pref_media_volumedown),
    GAME_MODE(7, R.string.prefs_game_mode),
    ANC_CYCLE(10, R.string.earfun_tap_action_noise_control_all_modes),
    ;

    companion object {
        fun fromCode(code: Int): QCYKeyAction? {
            val raw = code and 0xFF
            // 0x7F was observed to act as "no function", like 0.
            if (raw == 0x7F) {
                return NONE
            }
            return entries.find { it.code == raw }
        }

        fun fromPreference(value: String?): QCYKeyAction =
            entries.find { it.name.equals(value, ignoreCase = true) } ?: NONE
    }
}

/**
 * "Disconnect and power off" timeout: the earbuds power themselves off after
 * this many minutes without a Bluetooth connection. `0` disables it.
 *
 * The official app offers 5/10/30/60 minutes; the device stores the value as
 * a little-endian minute count in vendor command `0x1F`.
 */
enum class QCYDisconnectPowerOff(
    val minutes: Int,
    override val label: Int,
) : LabeledEntry {
    OFF(0, R.string.off),
    MIN_5(5, R.string.minutes_5),
    MIN_10(10, R.string.minutes_10),
    MIN_30(30, R.string.minutes_30),
    MIN_60(60, R.string.minutes_60),
    ;

    companion object {
        fun fromMinutes(minutes: Int): QCYDisconnectPowerOff? =
            entries.find { it.minutes == minutes }

        fun fromPreference(value: String?): QCYDisconnectPowerOff =
            entries.find { it.name.equals(value, ignoreCase = true) } ?: OFF
    }
}

/** Physical earbud side. Matches the `keyNum` byte in ADV attribute 2. */
enum class QCYKeySide(
    val keyNum: Int,
    val title: Int,
) {
    LEFT(1, R.string.left_earbud),
    RIGHT(2, R.string.right_earbud),
}

/** Touch gesture. Matches the `action` byte in ADV attribute 2. */
enum class QCYKeyGesture(
    val action: Int,
    val title: Int,
    val icon: Int,
) {
    SINGLE(1, R.string.single_tap, R.drawable.ic_filter_1),
    DOUBLE(2, R.string.double_tap, R.drawable.ic_filter_2),
    TRIPLE(3, R.string.triple_tap, R.drawable.ic_filter_3),
    QUADRUPLE(4, R.string.qcy_quadruple_tap, R.drawable.ic_filter_4),
    HOLD(5, R.string.tap_and_hold, R.drawable.ic_touch_long),
}

/** One configurable gesture slot (side + gesture) and its preference key. */
data class QCYKeyBinding(
    val side: QCYKeySide,
    val gesture: QCYKeyGesture,
    val preferenceKey: String,
)

/** Preference key for one configurable gesture slot. */
fun qcyKeyPreferenceKey(side: QCYKeySide, gesture: QCYKeyGesture): String = when (side) {
    QCYKeySide.LEFT -> when (gesture) {
        QCYKeyGesture.SINGLE -> DeviceSettingsPreferenceConst.PREF_QCY_KEY_LEFT_SINGLE
        QCYKeyGesture.DOUBLE -> DeviceSettingsPreferenceConst.PREF_QCY_KEY_LEFT_DOUBLE
        QCYKeyGesture.TRIPLE -> DeviceSettingsPreferenceConst.PREF_QCY_KEY_LEFT_TRIPLE
        QCYKeyGesture.QUADRUPLE -> DeviceSettingsPreferenceConst.PREF_QCY_KEY_LEFT_QUADRUPLE
        QCYKeyGesture.HOLD -> DeviceSettingsPreferenceConst.PREF_QCY_KEY_LEFT_HOLD
    }

    QCYKeySide.RIGHT -> when (gesture) {
        QCYKeyGesture.SINGLE -> DeviceSettingsPreferenceConst.PREF_QCY_KEY_RIGHT_SINGLE
        QCYKeyGesture.DOUBLE -> DeviceSettingsPreferenceConst.PREF_QCY_KEY_RIGHT_DOUBLE
        QCYKeyGesture.TRIPLE -> DeviceSettingsPreferenceConst.PREF_QCY_KEY_RIGHT_TRIPLE
        QCYKeyGesture.QUADRUPLE -> DeviceSettingsPreferenceConst.PREF_QCY_KEY_RIGHT_QUADRUPLE
        QCYKeyGesture.HOLD -> DeviceSettingsPreferenceConst.PREF_QCY_KEY_RIGHT_HOLD
    }
}

/** All gesture slots exposed in the settings UI, in display order. */
val QCY_KEY_BINDINGS: List<QCYKeyBinding> =
    QCYKeySide.entries.flatMap { side ->
        QCYKeyGesture.entries.map { gesture ->
            QCYKeyBinding(side, gesture, qcyKeyPreferenceKey(side, gesture))
        }
    }

/** The gesture slot for a preference key, if it is a touch-remapping preference. */
fun qcyKeyBindingForPreference(key: String): QCYKeyBinding? =
    QCY_KEY_BINDINGS.find { it.preferenceKey == key }

/**
 * One band of the ten-band equalizer the firmware exposes through custom
 * command `0x20` (tunneled inside RCSP command `0xFF`).
 *
 * [frequency] is the fixed center frequency in Hz. [qHundredths] is the filter
 * Q in hundredths; the Q values vary between the presets the vendor app writes,
 * and the defaults below were read back from the device (60 Hz uses 0.30,
 * 200-500 Hz use 1.50). They only affect the filter width, not the gain.
 */
data class QCYEqBandSpec(
    val frequency: Int,
    val qHundredths: Int,
    val title: Int,
    val preferenceKey: String,
)

/** The ten equalizer bands, in device order. */
val QCY_EQ_BANDS: List<QCYEqBandSpec> = listOf(
    QCYEqBandSpec(30, 30, R.string.qcy_eq_band_30, DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_0),
    QCYEqBandSpec(60, 30, R.string.qcy_eq_band_60, DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_1),
    QCYEqBandSpec(200, 150, R.string.qcy_eq_band_200, DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_2),
    QCYEqBandSpec(300, 150, R.string.qcy_eq_band_300, DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_3),
    QCYEqBandSpec(500, 150, R.string.qcy_eq_band_500, DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_4),
    QCYEqBandSpec(1800, 150, R.string.qcy_eq_band_1800, DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_5),
    QCYEqBandSpec(2600, 150, R.string.qcy_eq_band_2600, DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_6),
    QCYEqBandSpec(6500, 150, R.string.qcy_eq_band_6500, DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_7),
    QCYEqBandSpec(12000, 150, R.string.qcy_eq_band_12000, DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_8),
    QCYEqBandSpec(16000, 150, R.string.qcy_eq_band_16000, DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_9),
)

/** The preference keys of all equalizer bands, in device order. */
val QCY_EQ_BAND_KEYS: List<String> = QCY_EQ_BANDS.map { it.preferenceKey }

/** The band preference key for an index into [QCY_EQ_BANDS]. */
fun qcyEqBandPreferenceKey(index: Int): String? = QCY_EQ_BAND_KEYS.getOrNull(index)

/** The index of a band preference key, if it is an equalizer band preference. */
fun qcyEqBandIndexForPreference(key: String): Int? = QCY_EQ_BAND_KEYS.indexOf(key).takeIf { it >= 0 }

/**
 * Equalizer presets offered by Gadgetbridge.
 *
 * The device itself stores only the active curve: the firmware has no command
 * to enumerate the vendor app's preset curves. [FACTORY] is
 * the tuned "QCY default" curve read back from the earbuds after a reset;
 * [DEFAULT] is a flat curve. [gains] holds one value in dB (-12..12) per band
 * of [QCY_EQ_BANDS] for the sliders; [curve] carries the exact gains and Q
 * values for presets where that precision matters.
 */
enum class QCYEqPreset(
    override val label: Int,
    val gains: IntArray?,
    /** Slot written to the device. The official app tags its own presets 1..127. */
    val saveIndex: Int = QCYProtocol.EQ_SAVE_INDEX_CUSTOM,
    /** Exact curve for presets that must round-trip unchanged. */
    val curve: QCYEqCurve? = null,
) : LabeledEntry {
    /**
     * The tuned curve the earbuds use after a factory reset ("Default" in the
     * official app). Captured from a live T13 ANC2 read: slot 1, master gain
     * -4.77 dB, with the device's own per-band Q values.
     */
    FACTORY(
        R.string.qcy_eq_preset_factory,
        intArrayOf(-1, 1, -5, -2, -1, 1, 4, 2, 3, 0),
        saveIndex = QCYProtocol.EQ_SAVE_INDEX_FACTORY,
        curve = QCYEqCurve(
            points = listOf(
                QCYEqPoint(30, -150, 100),
                QCYEqPoint(60, 100, 100),
                QCYEqPoint(200, -550, 150),
                QCYEqPoint(300, -250, 150),
                QCYEqPoint(500, -150, 150),
                QCYEqPoint(1800, 100, 120),
                QCYEqPoint(2600, 370, 70),
                QCYEqPoint(6500, 150, 70),
                QCYEqPoint(12000, 250, 70),
                QCYEqPoint(16000, 0, 70),
            ),
            masterGainHundredths = -477,
        ),
    ),
    DEFAULT(R.string.qcy_eq_preset_flat, intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0)),
    BASS(R.string.haylou_s35_anc_eq_bass, intArrayOf(5, 4, 2, 0, 0, 0, 0, 1, 1, 1)),
    VOCAL(R.string.sony_equalizer_preset_vocal, intArrayOf(-1, 0, 1, 3, 4, 3, 1, 0, 0, 0)),
    TREBLE(R.string.ugreen_equalizer_treble, intArrayOf(0, 0, 0, 0, 0, 1, 2, 3, 4, 4)),
    ROCK(R.string.nothing_equalizer_rock, intArrayOf(4, 3, -1, -2, -1, 0, 2, 3, 4, 3)),
    /** Driven by the ten band sliders; has no fixed gains. */
    CUSTOM(R.string.custom, null),
    ;

    companion object {
        fun fromPreference(value: String?): QCYEqPreset =
            if (value == null) {
                DEFAULT
            } else {
                entries.find { it.name.equals(value, ignoreCase = true) } ?: CUSTOM
            }

        /** The preset whose curve exactly matches [gains], or CUSTOM. */
        fun forGains(gains: List<Int>): QCYEqPreset =
            entries.find { it.gains != null && it.gains.contentEquals(gains.toIntArray()) } ?: CUSTOM
    }
}
