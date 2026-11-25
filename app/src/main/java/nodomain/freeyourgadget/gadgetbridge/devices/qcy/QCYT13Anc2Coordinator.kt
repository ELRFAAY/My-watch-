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

import android.app.Activity
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_HEADPHONES_LOW_LATENCY
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_ANC_MODE
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_BALANCE
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_DELETE_PAIRING
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_DEVICE_NAME
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_DISCONNECT_POWER_OFF
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_EQ_PRESET
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_EQ_DELETE_PRESET
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_EQ_MASTER_GAIN
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_EQ_PRESET_NAME
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_EQ_REAPPLY
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_EQ_SAVE_PRESET
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_POWER_OFF_NOW
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_POWER_OFF_TIMER
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_RESET_DEFAULT
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_SLEEP_MODE
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSpecificSettingsScreen
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.dsl.DeviceSettingsSpec
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.dsl.ListEntry
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.dsl.components.enumList
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.dsl.deviceSettings
import nodomain.freeyourgadget.gadgetbridge.devices.AbstractBLEDeviceCoordinator
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceCoordinator
import nodomain.freeyourgadget.gadgetbridge.devices.cards.QuickControl
import nodomain.freeyourgadget.gadgetbridge.devices.cards.QuickControls
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYEqPreset
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYEqPresetStore
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYKeyAction
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYKeyGesture
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYKeySide
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCY_EQ_BANDS
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.qcyKeyPreferenceKey
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.BatteryConfig
import nodomain.freeyourgadget.gadgetbridge.service.DeviceSupport
import nodomain.freeyourgadget.gadgetbridge.service.devices.qcy.QCYDeviceSupport
import nodomain.freeyourgadget.gadgetbridge.service.devices.qcy.QCYProtocol
import nodomain.freeyourgadget.gadgetbridge.util.Prefs
import java.util.regex.Pattern

/**
 * QCY T13 ANC2 (model HT09, JieLi JL7006F6).
 *
 * Settings are controlled over the BLE `0000a002` service advertised by the
 * `QCY T13 ANC2-APP` companion advertisement; audio runs over classic A2DP.
 * Only the companion advertisement is matched: the audio device is paired by
 * the user in the system Bluetooth settings, which the pairing screen points
 * out (see [QCYT13Anc2PairingActivity]).
 */
class QCYT13Anc2Coordinator : AbstractBLEDeviceCoordinator() {
    override fun getSupportedDeviceName(): Pattern =
        Pattern.compile("^QCY T13 ANC2-APP$")

    override fun getManufacturer(): String = "QCY"

    /**
     * The BLE control endpoint is bonded during pairing. Gadgetbridge never
     * sets up the audio connection - the user connects the earbuds in the
     * system Bluetooth settings.
     */
    override fun getBondingStyle(): Int = BONDING_STYLE_NONE

    override fun getPairingActivity(): Class<out Activity> = QCYT13Anc2PairingActivity::class.java

    override fun createDeviceSupport(device: GBDevice): DeviceSupport = QCYDeviceSupport()

    override fun getDeviceNameResource(): Int = R.string.devicetype_qcy_t13_anc2

    override fun getDefaultIconResource(): Int = R.drawable.ic_device_headphones

    override fun getDeviceKind(device: GBDevice): DeviceCoordinator.DeviceKind =
        DeviceCoordinator.DeviceKind.EARBUDS

    // The firmware never reports a usable case level (the ADV case byte stays 0),
    // so expose only the two earbuds. The protocol still decodes the case byte
    // for the dock/undock EQ trigger.
    override fun getBatteryCount(device: GBDevice): Int = 2

    override fun getBatteryConfig(device: GBDevice): Array<BatteryConfig> = arrayOf(
        BatteryConfig(0, R.drawable.ic_buds_pro_left, R.string.left_earbud),
        BatteryConfig(1, R.drawable.ic_buds_pro_right, R.string.right_earbud),
    )

    override fun getQuickControls(device: GBDevice): List<QuickControl> =
        QuickControls.fromDeviceSettings(
            device = device,
            keys = listOf(PREF_QCY_ANC_MODE, PREF_HEADPHONES_LOW_LATENCY),
        )

    override fun getDeviceSettings(device: GBDevice): DeviceSettingsSpec = deviceSettings {
        DeviceSpecificSettingsScreen.AUDIO.screen {
            enumList<QCYAncMode>(
                key = PREF_QCY_ANC_MODE,
                title = R.string.prefs_active_noise_cancelling,
                icon = R.drawable.ic_surround,
                defaultValue = QCYAncMode.OFF,
            )
            switchSetting(
                key = PREF_HEADPHONES_LOW_LATENCY,
                title = R.string.prefs_game_mode,
                summary = R.string.earfun_low_latency_mode_hint,
                icon = R.drawable.ic_videogame,
                defaultValue = false,
            )
            seekbar(
                key = PREF_QCY_BALANCE,
                title = R.string.pref_balance,
                summary = R.string.qcy_balance_summary,
                icon = R.drawable.ic_volume_up,
                min = -50,
                max = 50,
                defaultValue = 0,
            )
        }

        screen(
            key = "pref_screen_qcy_equalizer",
            title = R.string.pref_header_equalizer,
            icon = R.drawable.ic_equalizer,
        ) {
            list(
                key = PREF_QCY_EQ_PRESET,
                title = R.string.prefs_equalizer_preset,
                icon = R.drawable.ic_equalizer,
                entriesProvider = { prefs -> eqPresetEntries(prefs) },
                defaultValue = QCYEqPreset.DEFAULT.name.lowercase(),
            )
            text(
                key = PREF_QCY_EQ_PRESET_NAME,
                title = R.string.qcy_eq_preset_name,
                summary = R.string.qcy_eq_preset_name_summary,
                icon = R.drawable.ic_edit,
                defaultValue = "",
                maxLength = QCYEqPresetStore.MAX_NAME_LENGTH,
            )
            action(
                key = PREF_QCY_EQ_SAVE_PRESET,
                title = R.string.save,
                summary = R.string.qcy_eq_save_preset_summary,
                icon = R.drawable.ic_save,
                onClick = { _, device ->
                    if (device != null) {
                        GBApplication.deviceService(device).onSendConfiguration(PREF_QCY_EQ_SAVE_PRESET)
                    }
                    true
                },
            )
            action(
                key = PREF_QCY_EQ_DELETE_PRESET,
                title = R.string.delete,
                summary = R.string.qcy_eq_delete_preset_summary,
                icon = R.drawable.ic_delete,
                confirmationMessage = R.string.qcy_eq_delete_preset_confirm,
                onClick = { _, device ->
                    if (device != null) {
                        GBApplication.deviceService(device).onSendConfiguration(PREF_QCY_EQ_DELETE_PRESET)
                    }
                    true
                },
            )
            action(
                key = PREF_QCY_EQ_REAPPLY,
                title = R.string.qcy_eq_reapply,
                summary = R.string.qcy_eq_reapply_summary,
                icon = R.drawable.ic_refresh,
                onClick = { _, device ->
                    if (device != null) {
                        GBApplication.deviceService(device).onSendConfiguration(PREF_QCY_EQ_REAPPLY)
                    }
                    true
                },
            )
            info(
                key = PREF_QCY_EQ_MASTER_GAIN,
                title = R.string.soundpeats_eq_master_gain,
                icon = R.drawable.ic_equalizer,
                summaryProvider = { context, prefs ->
                    context.getString(
                        R.string.qcy_eq_master_gain_value,
                        prefs.getInt(PREF_QCY_EQ_MASTER_GAIN, 0) / 100.0,
                    )
                },
            )
            QCY_EQ_BANDS.forEach { band ->
                seekbar(
                    key = band.preferenceKey,
                    title = band.title,
                    min = QCYProtocol.EQ_GAIN_MIN,
                    max = QCYProtocol.EQ_GAIN_MAX,
                    defaultValue = 0,
                    valueFormat = R.string.qcy_eq_band_db,
                )
            }
        }

        screen(
            key = "pref_screen_qcy_device_management",
            title = R.string.advanced_settings,
            icon = R.drawable.ic_settings_backup_restore,
        ) {
            // The firmware calls this "sleep mode", but all it does is disable
            // the touch controls until the earbuds go back into the case.
            switchSetting(
                key = PREF_QCY_SLEEP_MODE,
                title = R.string.qcy_disable_touch,
                summary = R.string.qcy_sleep_mode_summary,
                icon = R.drawable.ic_touch,
                defaultValue = false,
            )
            text(
                key = PREF_QCY_DEVICE_NAME,
                title = R.string.prefs_device_name,
                summary = R.string.qcy_rename_device_summary,
                icon = R.drawable.ic_edit,
                defaultValue = "",
                maxLength = 32,
                summaryProvider = { _, prefs ->
                    prefs.getString(PREF_QCY_DEVICE_NAME, "").orEmpty()
                },
            )
            seekbar(
                key = PREF_QCY_POWER_OFF_TIMER,
                title = R.string.qcy_power_off_timer_title,
                summary = R.string.qcy_power_off_timer_summary,
                icon = R.drawable.ic_timer,
                min = 0,
                max = QCYProtocol.POWER_OFF_TIMER_MAX,
                defaultValue = 0,
                step = 5,
                valueFormat = R.string.qcy_power_off_minutes,
            )
            list(
                key = PREF_QCY_DISCONNECT_POWER_OFF,
                title = R.string.soundcore_auto_power_off_title,
                summary = R.string.soundcore_auto_power_off_summary,
                icon = R.drawable.ic_power_settings_new,
                entries = QCYDisconnectPowerOff.entries.map { ListEntry.Res(it.name.lowercase(), it.label) },
                defaultValue = QCYDisconnectPowerOff.OFF.name.lowercase(),
            )
            action(
                key = PREF_QCY_POWER_OFF_NOW,
                title = R.string.controlcenter_power_off,
                summary = R.string.qcy_power_off_now_summary,
                icon = R.drawable.ic_power_settings_new,
                confirmationMessage = R.string.controlcenter_power_off_confirm_description,
                onClick = { _, device ->
                    if (device != null) {
                        GBApplication.deviceService(device).onSendConfiguration(PREF_QCY_POWER_OFF_NOW)
                    }
                    true
                },
            )
            action(
                key = PREF_QCY_RESET_DEFAULT,
                title = R.string.soundcore_equalizer_reset_title,
                summary = R.string.qcy_reset_default_summary,
                icon = R.drawable.ic_settings_backup_restore,
                confirmationMessage = R.string.qcy_reset_default_confirm,
                onClick = { _, device ->
                    if (device != null) {
                        GBApplication.deviceService(device).onSendConfiguration(PREF_QCY_RESET_DEFAULT)
                    }
                    true
                },
            )
            action(
                key = PREF_QCY_DELETE_PAIRING,
                title = R.string.qcy_delete_pairing,
                summary = R.string.qcy_delete_pairing_summary,
                icon = R.drawable.ic_delete_forever,
                confirmationMessage = R.string.qcy_delete_pairing_confirm,
                onClick = { _, device ->
                    if (device != null) {
                        GBApplication.deviceService(device).onSendConfiguration(PREF_QCY_DELETE_PAIRING)
                    }
                    true
                },
            )
        }

        DeviceSpecificSettingsScreen.TOUCH_OPTIONS.screen {
            QCYKeySide.entries.forEach { side ->
                category(
                    key = "qcy_touch_${side.name.lowercase()}",
                    title = side.title,
                ) {
                    QCYKeyGesture.entries.forEach { gesture ->
                        enumList<QCYKeyAction>(
                            key = qcyKeyPreferenceKey(side, gesture),
                            title = gesture.title,
                            icon = gesture.icon,
                            defaultValue = defaultKeyAction(side, gesture),
                        )
                    }
                }
            }
        }

        xmlScreen(
            DeviceSpecificSettingsScreen.CALLS_AND_NOTIFICATIONS,
            R.xml.devicesettings_headphones,
            connectedOnly = false,
        )
    }

    override fun supportsAppNotifications(device: GBDevice): Boolean = true

    override fun supportsPhoneCalls(device: GBDevice): Boolean = true

    override fun supportsCallControl(device: GBDevice): Boolean = true

    /** The firmware has no beep command; the support plays a tone on the phone (A2DP). */
    override fun supportsFindDevice(device: GBDevice): Boolean = true

    override fun supportsPowerOff(device: GBDevice): Boolean = true

    /**
     * The preset list: the built-in curves, the user's saved presets and the
     * slider-driven custom entry last. Saved presets are read from the device
     * preferences so the list refreshes after a save or delete.
     */
    private fun eqPresetEntries(prefs: Prefs): List<ListEntry> {
        val entries = mutableListOf<ListEntry>()
        QCYEqPreset.entries
            .filter { it != QCYEqPreset.CUSTOM }
            .forEach { preset ->
                entries.add(ListEntry.Res(preset.name.lowercase(), preset.label))
            }
        QCYEqPresetStore.load(prefs.preferences).forEach { saved ->
            entries.add(ListEntry.Text(QCYEqPresetStore.valueFor(saved.id), saved.name))
        }
        entries.add(ListEntry.Res(QCYEqPreset.CUSTOM.name.lowercase(), QCYEqPreset.CUSTOM.label))
        return entries
    }

    /**
     * The factory defaults observed on the T13 ANC2. The device reports the
     * real table on connect and the preferences are updated from it, so these
     * values only matter for the very first paint or if the device did not
     * answer.
     */
    private fun defaultKeyAction(side: QCYKeySide, gesture: QCYKeyGesture): QCYKeyAction =
        when (gesture) {
            QCYKeyGesture.SINGLE ->
                if (side == QCYKeySide.LEFT) QCYKeyAction.VOLUME_UP else QCYKeyAction.VOLUME_DOWN
            QCYKeyGesture.DOUBLE -> QCYKeyAction.PLAY_PAUSE
            QCYKeyGesture.TRIPLE ->
                if (side == QCYKeySide.LEFT) QCYKeyAction.VOICE_ASSISTANT else QCYKeyAction.NEXT
            QCYKeyGesture.QUADRUPLE -> QCYKeyAction.NONE
            QCYKeyGesture.HOLD ->
                if (side == QCYKeySide.LEFT) QCYKeyAction.GAME_MODE else QCYKeyAction.ANC_CYCLE
        }
}
