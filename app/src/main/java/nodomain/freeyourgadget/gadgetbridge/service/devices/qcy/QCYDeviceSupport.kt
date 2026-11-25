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
package nodomain.freeyourgadget.gadgetbridge.service.devices.qcy

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.content.ContextCompat
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_HEADPHONES_LOW_LATENCY
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_ANC_MODE
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_BALANCE
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_DELETE_PAIRING
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_DEVICE_NAME
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_DISCONNECT_POWER_OFF
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_EQ_DELETE_PRESET
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_EQ_PRESET
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_EQ_PRESET_NAME
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_EQ_REAPPLY
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_EQ_SAVE_PRESET
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_POWER_OFF_NOW
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_POWER_OFF_TIMER
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_RESET_DEFAULT
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_QCY_SLEEP_MODE
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEvent
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventBatteryInfo
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventUpdatePreferences
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYAncMode
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYDisconnectPowerOff
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYEqCurve
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYEqPreset
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYEqPresetStore
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYKeyAction
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYKeyBinding
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCY_EQ_BANDS
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.qcyEqBandIndexForPreference
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.qcyKeyBindingForPreference
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.BatteryState
import nodomain.freeyourgadget.gadgetbridge.service.AbstractHeadphoneBLEDeviceSupport
import nodomain.freeyourgadget.gadgetbridge.service.btle.TransactionBuilder
import nodomain.freeyourgadget.gadgetbridge.service.btle.actions.SetDeviceStateAction
import nodomain.freeyourgadget.gadgetbridge.util.GB
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.sin

/**
 * Connects to QCY earbuds over the `0000a002` JieLi RCSP control service while
 * audio keeps flowing over the Android-managed classic A2DP/HFP link.
 */
class QCYDeviceSupport : AbstractHeadphoneBLEDeviceSupport(LOG) {

    private val decoder = QCYProtocol.FrameDecoder()
    private val sn = AtomicInteger()

    /**
     * Last full touch-gesture table reported by the device. ADV attribute 2
     * contains reserved records (0x81..0x85 per side) that are not exposed in
     * the UI; keeping the complete table lets us write it back unchanged.
     */
    @Volatile
    private var keySettings: List<QCYProtocol.KeySetting>? = null

    /**
     * Last Bluetooth name reported by the device. Used to avoid writing the
     * name back when the preference was updated from a device poll.
     */
    @Volatile
    private var deviceName: String? = null

    /**
     * Name written by the user but not yet reported back by the earbuds. The
     * firmware only applies a rename after a restart, so the poll keeps
     * returning the old name until then; ignore that stale value instead of
     * reverting the row the user just edited.
     */
    @Volatile
    private var pendingDeviceName: String? = null

    /**
     * Name of a preset the user asked to save. The support first re-reads the
     * equalizer from the earbuds, so "save current EQ" stores what the device
     * actually has (including exact gains/Q) rather than a stale slider view.
     */
    @Volatile
    private var pendingEqSaveName: String? = null

    /**
     * Set when a reconnect or case-cycle trigger fires. Always uses the
     * force path, which first writes a flat curve and then the target, because
     * the firmware applies an EQ only when the profile content actually
     * changes.
     */
    @Volatile
    private var forceEqReapplyOnNextRead = false

    /**
     * Fallback case-cycle detection. Some firmware revisions keep A2DP alive
     * while charging; the battery charging bits still change when the buds are
     * docked and removed, so re-apply the EQ on that falling edge too.
     */
    @Volatile
    private var leftCharging = false

    @Volatile
    private var rightCharging = false

    @Volatile
    private var bothBudsWereCharging = false

    @Volatile
    private var caseWasDocked = false

    /**
     * "Find headset" in the official app plays a ringing tone on the phone,
     * which is routed to the earbuds over the active A2DP link. The firmware
     * has no find/beep command, so this support generates the tone itself and
     * plays it on the A2DP output.
     */
    private var findTrack: AudioTrack? = null

    /**
     * Media volume is raised to the maximum while the find tone plays and then
     * restored, like the official app does, so the earbuds play the tone at a
     * noticeable level even if the user keeps media volume low.
     */
    private var findAudioManager: AudioManager? = null
    private var findPreviousVolume = -1

    /**
     * Audio runs over the classic A2DP link, which is a different Bluetooth
     * address from the BLE control endpoint. Unlike the BLE link it does drop
     * when the buds are put in the case, so its reconnect is the reliable
     * signal to re-apply the selected equalizer after a case cycle.
     */
    private var a2dpReceiver: BroadcastReceiver? = null

    /**
     * Freshness poll. The control link does not actually need keep-alive
     * traffic: the firmware keeps an idle GATT link up indefinitely (verified
     * with 150 s of silence, without the notify subscription, still answering
     * afterwards). What looks like an idle drop is the earbuds powering off a
     * few minutes after the classic link goes away (vendor `0x1F`, five
     * minutes on the tested device), which no BLE traffic prevents. The poll
     * exists because the device does not push state on its own: it only sends
     * a data-less `0xC4` "settings changed" ping, and battery changes are not
     * pushed at all. The official app polls the ADV state about every three
     * seconds for the same reason.
     */
    private val pollHandler = Handler(Looper.getMainLooper())
    private val polling = AtomicBoolean(false)
    private var pollCount = 0

    private val statePoll = object : Runnable {
        override fun run() {
            if (!polling.get()) {
                return
            }
            if (device.isInitialized()) {
                pollCount++
                try {
                    sendCommand("ADV state poll", QCYProtocol.encodeGetAdvInfo(nextSn(), QCYProtocol.ADV_STATE_POLL_MASK))
                    sendCommand("battery poll", QCYProtocol.encodeGetAdvInfo(nextSn(), QCYProtocol.ADV_MASK_BATTERY))
                    // The equalizer profile rarely changes and its reply is
                    // larger, so only refresh it on every third poll.
                    if (pollCount % 3 == 0) {
                        sendCommand("EQ state poll", QCYProtocol.encodeGetEq(nextSn()))
                    }
                } catch (e: IOException) {
                    LOG.warn("Failed to poll: {}", e.message)
                }
            }
            pollHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val writeCharacteristic: BluetoothGattCharacteristic?
        get() = getCharacteristic(QCYProtocol.UUID_CHARACTERISTIC_WRITE)
            ?: getCharacteristic(QCYProtocol.UUID_CHARACTERISTIC_WRITE_ALT)

    private val notifyCharacteristic: BluetoothGattCharacteristic?
        get() = getCharacteristic(QCYProtocol.UUID_CHARACTERISTIC_NOTIFY)
            ?: getCharacteristic(QCYProtocol.UUID_CHARACTERISTIC_NOTIFY_ALT)

    init {
        addSupportedService(QCYProtocol.UUID_SERVICE_A001)
        addSupportedService(QCYProtocol.UUID_SERVICE_A002)
    }

    override fun setContext(gbDevice: GBDevice, btAdapter: BluetoothAdapter, context: Context) {
        super.setContext(gbDevice, btAdapter, context)
        registerAudioProfileReceiver()
    }

    /**
     * A2DP/HFP connect when the buds come out of the case, even if the BLE
     * control link never dropped. Both are separate classic-Bluetooth
     * endpoints, so match them by name (the classic device has no "-APP"
     * suffix) or by address.
     */
    private fun registerAudioProfileReceiver() {
        if (a2dpReceiver != null) {
            return
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                val action = intent.action ?: return
                if (action != A2DP_STATE_CHANGED && action != HEADSET_STATE_CHANGED) {
                    return
                }
                val state = intent.getIntExtra(
                    BluetoothProfile.EXTRA_STATE,
                    BluetoothProfile.STATE_DISCONNECTED,
                )
                val btDevice = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                LOG.debug("Audio profile {} state={} device={}", action, state, btDevice?.address)
                if (btDevice == null) {
                    return
                }
                // The name needs BLUETOOTH_CONNECT; without it only the address can be matched.
                val name = try {
                    btDevice.name
                } catch (e: SecurityException) {
                    LOG.warn("Cannot read the name of {} without BLUETOOTH_CONNECT", btDevice.address)
                    null
                }
                val a2dpName = name?.removeSuffix("-APP")
                val matches = btDevice.address.equals(device.address, ignoreCase = true) ||
                    (a2dpName != null && device.name.removeSuffix("-APP").equals(a2dpName, ignoreCase = true)) ||
                    (a2dpName != null && device.aliasOrName.removeSuffix("-APP").equals(a2dpName, ignoreCase = true))
                if (!matches) {
                    return
                }
                when (state) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        LOG.info("Audio profile connected to {}, scheduling EQ re-apply", name ?: btDevice.address)
                        scheduleEqReapply()
                    }

                    BluetoothProfile.STATE_DISCONNECTED -> {
                        LOG.info("Audio profile disconnected from {}", name ?: btDevice.address)
                        // Do not let the find tone fall back to the phone speaker.
                        stopFindTone()
                    }
                }
            }
        }
        try {
            val filter = IntentFilter().apply {
                addAction(A2DP_STATE_CHANGED)
                addAction(HEADSET_STATE_CHANGED)
            }
            // The profile states are broadcast by the Bluetooth process, not by
            // the system server, so a receiver that is not exported never gets
            // them (Android 14+). Both actions are protected broadcasts.
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
            a2dpReceiver = receiver
            LOG.info("Registered audio profile receiver")
        } catch (e: Exception) {
            LOG.warn("Failed to register audio profile receiver", e)
        }
    }

    override fun dispose() {
        stopPolling()
        stopFindTone()
        a2dpReceiver?.let {
            try {
                context.unregisterReceiver(it)
            } catch (e: IllegalArgumentException) {
                LOG.debug("A2DP receiver was already unregistered")
            }
            a2dpReceiver = null
        }
        super.dispose()
    }

    override fun initializeDevice(builder: TransactionBuilder): TransactionBuilder {
        decoder.reset()
        // Defensive: a reconnect can reuse this support after dispose().
        registerAudioProfileReceiver()
        // A reconnect is the point where a pending rename has been applied.
        pendingDeviceName = null
        deviceName = null
        pendingEqSaveName = null
        forceEqReapplyOnNextRead = false
        // Only re-apply when a preset was explicitly chosen before. On a
        // fresh install leave the earbuds' factory curve untouched.
        forceEqReapplyOnNextRead =
            GBApplication.getDeviceSpecificSharedPrefs(device.address)
                .getString(PREF_QCY_EQ_PRESET, null) != null
        builder.add(SetDeviceStateAction(device, GBDevice.State.INITIALIZING, context))
        val notifyCharacteristic = notifyCharacteristic
        if (writeCharacteristic == null || notifyCharacteristic == null) {
            LOG.warn("Control service characteristics not available, not initializing")
            builder.add(SetDeviceStateAction(device, GBDevice.State.NOT_CONNECTED, context))
            return builder
        }
        device.setFirmwareVersion("N/A")
        builder.requestMtu(247)
        builder.notify(notifyCharacteristic, true)

        write(builder, QCYProtocol.encodeGetTargetInfo(nextSn()))
        // Battery (left/right/case), work mode, in-ear, ANC and balance state
        // in one request - the set the official QCY app polls.
        write(builder, QCYProtocol.encodeGetAdvInfo(nextSn(), QCYProtocol.ADV_STATE_POLL_MASK))
        // The combined ADV response often omits battery, so ask for it
        // explicitly; this also lets the support detect a case dock/undock.
        write(builder, QCYProtocol.encodeGetAdvInfo(nextSn(), QCYProtocol.ADV_MASK_BATTERY))
        // The gesture table is larger, so request it separately. This also
        // matches the official app, which only reads it when needed.
        write(builder, QCYProtocol.encodeGetKeySettings(nextSn()))
        write(builder, QCYProtocol.encodeGetEq(nextSn()))
        // Power management values are not part of the ADV state mask.
        write(builder, QCYProtocol.encodeGetPowerOffTimer(nextSn()))
        write(builder, QCYProtocol.encodeGetDisconnectPowerOff(nextSn()))
        // Ask the buds to push battery/state changes as they happen.
        write(builder, QCYProtocol.encodeAdvNotify(nextSn(), true))

        builder.add(SetDeviceStateAction(device, GBDevice.State.INITIALIZED, context))

        startPolling()
        return builder
    }

    private fun startPolling() {
        if (polling.compareAndSet(false, true)) {
            pollHandler.postDelayed(statePoll, POLL_INTERVAL_MS)
        }
    }

    private fun stopPolling() {
        polling.set(false)
        pollHandler.removeCallbacks(statePoll)
    }

    override fun onSendConfiguration(config: String) {
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(device.address)

        when (config) {
            PREF_QCY_ANC_MODE -> {
                val mode = QCYAncMode.fromPreference(prefs.getString(PREF_QCY_ANC_MODE, null))
                sendCommand("set ANC mode to $mode", QCYProtocol.encodeAncMode(nextSn(), mode))
            }
            PREF_HEADPHONES_LOW_LATENCY -> {
                val enabled = prefs.getBoolean(PREF_HEADPHONES_LOW_LATENCY, false)
                sendCommand("set game mode", QCYProtocol.encodeGameMode(nextSn(), enabled))
            }
            PREF_QCY_SLEEP_MODE -> {
                val enabled = prefs.getBoolean(PREF_QCY_SLEEP_MODE, false)
                sendCommand("set sleep mode", QCYProtocol.encodeSleepMode(nextSn(), enabled))
            }
            PREF_QCY_DEVICE_NAME -> {
                val name = prefs.getString(PREF_QCY_DEVICE_NAME, null)?.trim().orEmpty()
                if (name.isEmpty()) {
                    LOG.warn("Ignoring empty device name")
                    deviceName?.let {
                        evaluateGBDeviceEvent(GBDeviceEventUpdatePreferences(PREF_QCY_DEVICE_NAME, it))
                    }
                } else if (name != deviceName) {
                    deviceName = name
                    pendingDeviceName = name
                    sendCommand("rename device to $name", QCYProtocol.encodeSetDeviceName(nextSn(), name))
                }
            }
            PREF_QCY_POWER_OFF_TIMER -> {
                val minutes = prefs.getInt(PREF_QCY_POWER_OFF_TIMER, 0)
                val frame = if (minutes <= 0) {
                    QCYProtocol.encodeDisablePowerOffTimer(nextSn())
                } else {
                    QCYProtocol.encodeSetPowerOffTimer(nextSn(), minutes)
                }
                sendCommand("set power-off timer to $minutes min", frame)
            }
            PREF_QCY_DISCONNECT_POWER_OFF -> {
                val option = QCYDisconnectPowerOff.fromPreference(prefs.getString(PREF_QCY_DISCONNECT_POWER_OFF, null))
                sendCommand(
                    "set disconnect power-off to ${option.minutes} min",
                    QCYProtocol.encodeSetDisconnectPowerOff(nextSn(), option.minutes),
                )
            }
            PREF_QCY_POWER_OFF_NOW -> {
                sendCommand("power off now", QCYProtocol.encodeSetPowerOffTimer(nextSn(), 0))
            }
            PREF_QCY_RESET_DEFAULT -> {
                sendCommand("reset to default", QCYProtocol.encodeAdvSysOp(nextSn(), QCYProtocol.ADV_SYS_OP_RESTORE))
                scheduleStateRefresh(1000)
            }
            PREF_QCY_DELETE_PAIRING -> {
                sendCommand("delete pairing records", QCYProtocol.encodeAdvSysOp(nextSn(), QCYProtocol.ADV_SYS_OP_CLEAR_PAIR))
            }
            PREF_QCY_BALANCE -> {
                val balance = prefs.getInt(PREF_QCY_BALANCE, 0)
                sendCommand("set balance to $balance", QCYProtocol.encodeSetBalance(nextSn(), balance))
            }
            PREF_QCY_EQ_PRESET -> {
                applyEqPreset()
            }
            PREF_QCY_EQ_SAVE_PRESET -> {
                saveCurrentEqAsPreset()
            }
            PREF_QCY_EQ_DELETE_PRESET -> {
                deleteSelectedEqPreset()
            }
            PREF_QCY_EQ_REAPPLY -> {
                applyEqPreset(force = true)
            }
            else -> {
                val bandIndex = qcyEqBandIndexForPreference(config)
                if (bandIndex != null) {
                    val gains = bandGainsFromPrefs()
                    sendCommand("set EQ band $bandIndex", QCYProtocol.encodeSetEqFromGains(nextSn(), gains))
                    // A manual band change leaves the preset list; reflect that.
                    if (QCYEqPreset.forGains(gains) == QCYEqPreset.CUSTOM) {
                        evaluateGBDeviceEvent(
                            GBDeviceEventUpdatePreferences(PREF_QCY_EQ_PRESET, QCYEqPreset.CUSTOM.name.lowercase())
                        )
                    }
                } else {
                    val binding = qcyKeyBindingForPreference(config)
                    if (binding != null) {
                        val action = QCYKeyAction.fromPreference(prefs.getString(config, null))
                        sendKeySettings(binding, action)
                    } else {
                        LOG.debug("Unhandled configuration: {}", config)
                    }
                }
            }
        }

        super.onSendConfiguration(config)
    }

    private fun bandGainsFromPrefs(): List<Int> {
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(device.address)
        return QCY_EQ_BANDS.map { prefs.getInt(it.preferenceKey, 0) }
    }

    private fun bandPreferenceUpdate(gains: List<Int>): GBDeviceEventUpdatePreferences {
        val updates = mutableMapOf<String, Any>()
        QCY_EQ_BANDS.forEachIndexed { index, band ->
            updates[band.preferenceKey] = gains.getOrElse(index) { 0 }
        }
        return GBDeviceEventUpdatePreferences(updates)
    }

    /**
     * The earbuds keep the active EQ profile in flash but boot their DSP with
     * the default curve after a case cycle. Re-read the EQ after the audio
     * link comes back and, once the response arrives, write the selected
     * profile again. The BLE control link often stays up across the case
     * cycle, so A2DP is the reliable trigger.
     */
    private fun scheduleEqReapply() {
        if (GBApplication.getDeviceSpecificSharedPrefs(device.address)
                .getString(PREF_QCY_EQ_PRESET, null) == null) {
            return
        }
        forceEqReapplyOnNextRead = true
        pollHandler.postDelayed({
            if (!forceEqReapplyOnNextRead || !device.isInitialized()) {
                return@postDelayed
            }
            sendCommand("read EQ after A2DP connect", QCYProtocol.encodeGetEq(nextSn()))
        }, A2DP_EQ_REAPPLY_DELAY_MS)
    }

    /**
     * Detects the buds going into and out of the case from the charging bits,
     * as a fallback for firmware that leaves A2DP connected while charging.
     */
    private fun trackBatteryState(event: GBDeviceEventBatteryInfo) {
        val charging = event.state == BatteryState.BATTERY_CHARGING
        when (event.batteryIndex) {
            QCYProtocol.BATTERY_INDEX_LEFT -> leftCharging = charging
            QCYProtocol.BATTERY_INDEX_RIGHT -> rightCharging = charging
            QCYProtocol.BATTERY_INDEX_CASE -> {
                // The case byte is non-zero while the buds are docked and 0
                // (mapped to BATTERY_UNKNOWN) while they are out.
                val docked = event.level != GBDevice.BATTERY_UNKNOWN.toInt()
                if (caseWasDocked && !docked) {
                    LOG.info("Earbuds removed from case, scheduling EQ re-apply")
                    scheduleEqReapply()
                }
                caseWasDocked = docked
                return
            }

            else -> return
        }
        if (leftCharging && rightCharging) {
            if (!bothBudsWereCharging) {
                bothBudsWereCharging = true
                LOG.debug("Both earbuds charging, armed EQ re-apply for undock")
            }
        } else if (bothBudsWereCharging) {
            bothBudsWereCharging = false
            LOG.info("Earbuds undocked, scheduling EQ re-apply")
            scheduleEqReapply()
        }
    }

    /** A resolved preset, independent of any intermediate device state. */
    private data class EqTarget(
        val curve: QCYEqCurve,
        val saveIndex: Int,
        val presetValue: String,
        val savedName: String? = null,
    )

    private fun resolveEqTarget(): EqTarget {
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(device.address)
        val value = prefs.getString(PREF_QCY_EQ_PRESET, null)
        QCYEqPresetStore.find(value, QCYEqPresetStore.load(prefs))?.let { saved ->
            return EqTarget(
                curve = saved.curve,
                saveIndex = saved.id,
                presetValue = QCYEqPresetStore.valueFor(saved.id),
                savedName = saved.name,
            )
        }

        val preset = QCYEqPreset.fromPreference(value)
        val curve = preset.curve
        val gains = preset.gains
        return when {
            curve != null -> EqTarget(curve, preset.saveIndex, preset.name.lowercase())
            gains != null -> EqTarget(
                QCYEqCurve.fromGains(gains.toList()),
                preset.saveIndex,
                preset.name.lowercase(),
            )
            else -> EqTarget(
                QCYEqCurve.fromGains(bandGainsFromPrefs()),
                QCYProtocol.EQ_SAVE_INDEX_CUSTOM,
                QCYEqPreset.CUSTOM.name.lowercase(),
            )
        }
    }

    private fun writeEqTarget(target: EqTarget) {
        sendCommand(
            "set EQ ${target.presetValue}",
            QCYProtocol.encodeSetEqCurve(nextSn(), target.saveIndex, target.curve),
        )
        evaluateGBDeviceEvent(bandPreferenceUpdate(target.curve.gains()))
        val updates = hashMapOf<String, Any>(PREF_QCY_EQ_PRESET to target.presetValue)
        target.savedName?.let { updates[PREF_QCY_EQ_PRESET_NAME] = it }
        evaluateGBDeviceEvent(GBDeviceEventUpdatePreferences(updates))
    }

    /**
     * Applies the preset selected in the UI.
     *
     * [force] is used after a case cycle. The earbuds then report the same
     * profile as before even though their DSP is back on the default curve, and
     * they only apply an EQ when the profile content changes. So the forced
     * path first writes a flat curve, then the target curve — the same sequence
     * as manually selecting a different preset.
     */
    private fun applyEqPreset(force: Boolean = false) {
        val target = resolveEqTarget()
        if (force) {
            val flat = QCYEqCurve.fromGains(List(QCY_EQ_BANDS.size) { 0 })
            sendCommand(
                "reset EQ before re-apply",
                QCYProtocol.encodeSetEqCurve(nextSn(), QCYProtocol.EQ_SAVE_INDEX_CUSTOM, flat),
            )
            pollHandler.postDelayed({ writeEqTarget(target) }, EQ_FORCE_STEP_DELAY_MS)
        } else {
            writeEqTarget(target)
        }
    }

    /**
     * Starts saving the current earbud curve under the name entered in the UI.
     * A fresh EQ read is requested first so the stored preset keeps the exact
     * gains, Q values and master gain, even if the periodic poll is stale.
     */
    private fun saveCurrentEqAsPreset() {
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(device.address)
        val name = QCYEqPresetStore.sanitizeName(prefs.getString(PREF_QCY_EQ_PRESET_NAME, "").orEmpty())
        if (name.isEmpty()) {
            GB.toast(
                context,
                context.getString(R.string.qcy_eq_preset_name_required),
                Toast.LENGTH_SHORT,
                GB.WARN,
            )
            return
        }
        if (QCYEqPresetStore.upsert(QCYEqPresetStore.load(prefs), name, QCYEqCurve.fromGains(bandGainsFromPrefs())) == null) {
            GB.toast(
                context,
                context.getString(R.string.qcy_eq_preset_limit_reached),
                Toast.LENGTH_SHORT,
                GB.WARN,
            )
            return
        }

        pendingEqSaveName = name
        sendCommand("read EQ before saving preset", QCYProtocol.encodeGetEq(nextSn()))
        // The firmware normally answers within a second. Fall back to the
        // slider values if the read response never arrives.
        pollHandler.postDelayed({
            if (pendingEqSaveName == name) {
                pendingEqSaveName = null
                saveEqPreset(name, QCYEqCurve.fromGains(bandGainsFromPrefs()))
            }
        }, EQ_SAVE_READ_TIMEOUT_MS)
    }

    private fun saveEqPreset(name: String, curve: QCYEqCurve) {
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(device.address)
        val result = QCYEqPresetStore.upsert(QCYEqPresetStore.load(prefs), name, curve)
        if (result == null) {
            GB.toast(
                context,
                context.getString(R.string.qcy_eq_preset_limit_reached),
                Toast.LENGTH_SHORT,
                GB.WARN,
            )
            return
        }

        val (updated, preset) = result
        QCYEqPresetStore.store(prefs, updated)
        evaluateGBDeviceEvent(
            GBDeviceEventUpdatePreferences(
                hashMapOf<String, Any>(
                    PREF_QCY_EQ_PRESET to QCYEqPresetStore.valueFor(preset.id),
                    PREF_QCY_EQ_PRESET_NAME to preset.name,
                )
            )
        )
        sendCommand(
            "save EQ preset ${preset.name}",
            QCYProtocol.encodeSetEqCurve(nextSn(), preset.id, preset.curve),
        )
        GB.toast(
            context,
            context.getString(R.string.qcy_eq_preset_saved, preset.name),
            Toast.LENGTH_SHORT,
            GB.INFO,
        )
    }

    private fun deleteSelectedEqPreset() {
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(device.address)
        val id = QCYEqPresetStore.idForValue(prefs.getString(PREF_QCY_EQ_PRESET, null))
        if (id == null) {
            GB.toast(
                context,
                context.getString(R.string.qcy_eq_preset_no_selection),
                Toast.LENGTH_SHORT,
                GB.WARN,
            )
            return
        }

        val presets = QCYEqPresetStore.load(prefs)
        val deleted = presets.firstOrNull { it.id == id }
        QCYEqPresetStore.store(prefs, QCYEqPresetStore.remove(presets, id))
        evaluateGBDeviceEvent(
            GBDeviceEventUpdatePreferences(
                PREF_QCY_EQ_PRESET,
                QCYEqPreset.forGains(bandGainsFromPrefs()).name.lowercase(),
            )
        )
        if (deleted != null) {
            GB.toast(
                context,
                context.getString(R.string.qcy_eq_preset_deleted, deleted.name),
                Toast.LENGTH_SHORT,
                GB.INFO,
            )
        }
    }

    /**
     * Picks the UI entry matching a profile read from the device. A saved
     * preset wins when its curve (and, preferably, its save index) matches, so
     * selecting it again round-trips the exact curve instead of a rounded
     * built-in approximation.
     */
    private fun resolveEqPresetValue(prefs: SharedPreferences, state: QCYProtocol.EqState): String {
        val curve = state.toCurve()
        val saved = QCYEqPresetStore.load(prefs)

        // The save index identifies a saved "my sound effect" slot. Keep the
        // library in sync when the same slot was changed by another app.
        val savedSlot = saved.firstOrNull { it.id == state.saveIndex }
        if (savedSlot != null) {
            if (!savedSlot.curve.matches(curve)) {
                QCYEqPresetStore.store(
                    prefs,
                    saved.map { if (it.id == savedSlot.id) it.copy(curve = curve) else it },
                )
            }
            return QCYEqPresetStore.valueFor(savedSlot.id)
        }

        // The device is on a built-in slot (1 = QCY default, 128 = custom /
        // Gadgetbridge preset). Prefer that preset over an identical saved
        // curve, so selecting "QCY default" does not jump to a saved copy.
        val gains = curve.gains()
        val slotPreset = QCYEqPreset.entries.firstOrNull {
            val presetGains = it.gains
            it != QCYEqPreset.CUSTOM && presetGains != null &&
                it.saveIndex == state.saveIndex && presetGains.contentEquals(gains.toIntArray())
        }
        if (slotPreset != null) {
            return slotPreset.name.lowercase()
        }

        saved.firstOrNull { it.curve.matches(curve) }?.let {
            return QCYEqPresetStore.valueFor(it.id)
        }
        return QCYEqPreset.forGains(gains).name.lowercase()
    }

    override fun onCharacteristicChanged(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray
    ): Boolean {
        super.onCharacteristicChanged(gatt, characteristic, value)

        if (characteristic.uuid == QCYProtocol.UUID_CHARACTERISTIC_NOTIFY ||
            characteristic.uuid == QCYProtocol.UUID_CHARACTERISTIC_NOTIFY_ALT
        ) {
            LOG.debug("INCOMING: {}", GB.hexdump(value))
            for (frame in decoder.append(value)) {
                LOG.debug("RCSP frame: flag=0x{} cmd=0x{} payload={}",
                    Integer.toHexString(frame.flag), Integer.toHexString(frame.cmd), GB.hexdump(frame.payload))

                // Unsolicited "a setting changed on the device" ping: re-read
                // the state right away instead of waiting for the next poll.
                if (frame.cmd == QCYProtocol.CMD_REQUEST_ADV_OP) {
                    LOG.debug("Device reports changed settings, re-polling")
                    try {
                        sendCommand("re-poll after push", QCYProtocol.encodeGetAdvInfo(nextSn(), QCYProtocol.ADV_STATE_POLL_MASK))
                        sendCommand("re-poll EQ after push", QCYProtocol.encodeGetEq(nextSn()))
                        sendCommand("re-poll power-off timer after push", QCYProtocol.encodeGetPowerOffTimer(nextSn()))
                        sendCommand("re-poll disconnect power-off after push", QCYProtocol.encodeGetDisconnectPowerOff(nextSn()))
                    } catch (e: IOException) {
                        LOG.warn("Failed to re-poll: {}", e.message)
                    }
                }

                QCYProtocol.keySettingsFromFrame(frame)?.takeIf { it.isNotEmpty() }?.let {
                    keySettings = it
                    LOG.debug("Key settings: {}", it.joinToString { k -> "${k.keyNum}/${k.action}/${k.function}" })
                }

                val eqState = QCYProtocol.eqStateFromFrame(frame)
                if (eqState != null) {
                    val pendingSave = pendingEqSaveName
                    if (pendingSave != null) {
                        pendingEqSaveName = null
                        saveEqPreset(pendingSave, eqState.toCurve())
                    }
                    if (forceEqReapplyOnNextRead) {
                        forceEqReapplyOnNextRead = false
                        applyEqPreset(force = true)
                    }
                }

                val events: List<GBDeviceEvent> = QCYProtocol.decodeResponse(frame)
                for (event in events) {
                    if (event is GBDeviceEventBatteryInfo) {
                        trackBatteryState(event)
                        // Evaluating a battery event indexes the coordinator's
                        // battery configs, so only an exposed index may be
                        // passed on. The case level is decoded for the dock
                        // detection above but is not listed by the coordinator.
                        if (event.batteryIndex >= device.deviceCoordinator.getBatteryConfig(device).size) {
                            continue
                        }
                    }
                    if (event is GBDeviceEventUpdatePreferences) {
                        // The protocol decoder only knows the built-in curves.
                        // Prefer a saved preset (or the exact factory curve)
                        // when the reported profile matches one.
                        if (eqState != null && event.preferences.containsKey(PREF_QCY_EQ_PRESET)) {
                            event.preferences[PREF_QCY_EQ_PRESET] = resolveEqPresetValue(
                                GBApplication.getDeviceSpecificSharedPrefs(device.address),
                                eqState,
                            )
                        }
                        val reportedName = event.preferences[PREF_QCY_DEVICE_NAME] as? String
                        val pending = pendingDeviceName
                        if (reportedName != null && pending != null && reportedName != pending) {
                            // The buds still advertise the old name until they
                            // are restarted; keep the name the user entered.
                            evaluateGBDeviceEvent(
                                GBDeviceEventUpdatePreferences(
                                    HashMap(event.preferences).apply { remove(PREF_QCY_DEVICE_NAME) }
                                )
                            )
                            continue
                        }
                        if (reportedName != null) {
                            deviceName = reportedName
                            pendingDeviceName = null
                        }
                    }
                    evaluateGBDeviceEvent(event)
                }
            }
            return true
        }

        LOG.warn("Unhandled characteristic {} -> {}", characteristic.uuid, GB.hexdump(value))
        return false
    }

    override fun onPowerOff() {
        sendCommand("power off", QCYProtocol.encodeSetPowerOffTimer(nextSn(), 0))
    }

    /**
     * The T13 ANC2 firmware has no find/beep command; the official app's "Find
     * headset" simply plays a looping ringtone on the phone, which Android
     * routes to the earbuds over A2DP. Do the same, and stop it from the
     * find-device snackbar.
     */
    override fun onFindDevice(start: Boolean) {
        if (start) {
            startFindTone()
        } else {
            stopFindTone()
        }
    }

    private fun startFindTone() {
        stopFindTone()
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val a2dpOutput = audioManager
                .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            if (a2dpOutput == null) {
                // Without A2DP the tone would blast out of the phone speaker,
                // which is not what "find my earbuds" means.
                LOG.info("Not playing find tone: earbuds are not connected for audio")
                pollHandler.post {
                    Toast.makeText(context, R.string.qcy_find_no_audio, Toast.LENGTH_SHORT).show()
                }
                return
            }

            val samples = buildFindBeep()
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(FIND_TONE_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()
            // A static track is created in STATE_NO_STATIC_DATA and only becomes
            // STATE_INITIALIZED once its buffer has been written, so only the
            // uninitialized state means the track cannot be used.
            if (track.state == AudioTrack.STATE_UNINITIALIZED) {
                LOG.warn("Could not initialize the find tone")
                track.release()
                return
            }
            if (track.write(samples, 0, samples.size) != samples.size) {
                LOG.warn("Could not fill the find tone buffer")
                track.release()
                return
            }
            if (track.setLoopPoints(0, samples.size, -1) != AudioTrack.SUCCESS) {
                LOG.warn("Could not loop the find tone")
                track.release()
                return
            }
            if (!track.setPreferredDevice(a2dpOutput)) {
                // Never fall back to the phone speaker at full volume.
                LOG.warn("Could not route find tone to A2DP, not playing")
                track.release()
                pollHandler.post {
                    Toast.makeText(context, R.string.qcy_find_no_audio, Toast.LENGTH_SHORT).show()
                }
                return
            }
            findTrack = track

            findAudioManager = audioManager
            findPreviousVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            try {
                audioManager.setStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
                    0,
                )
            } catch (e: SecurityException) {
                LOG.warn("Could not raise media volume for find tone", e)
            }

            track.play()
            LOG.info("Playing find-headset tone")
        } catch (e: Exception) {
            LOG.warn("Failed to play find-headset tone", e)
            stopFindTone()
        }
    }

    private fun stopFindTone() {
        findTrack?.let {
            try {
                if (it.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    it.stop()
                }
            } catch (e: IllegalStateException) {
                LOG.debug("Find tone was already stopped")
            } finally {
                it.release()
            }
        }
        findTrack = null

        findAudioManager?.let { audioManager ->
            if (findPreviousVolume >= 0) {
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, findPreviousVolume, 0)
                } catch (e: SecurityException) {
                    LOG.warn("Could not restore media volume after find tone", e)
                }
            }
        }
        findAudioManager = null
        findPreviousVolume = -1
    }

    /**
     * Six short beeps alternating between 2.7 and 3.3 kHz, generated on the
     * fly so the tone does not need a bundled audio file.
     */
    private fun buildFindBeep(): ShortArray {
        val beepFrames = (0.13 * FIND_TONE_SAMPLE_RATE).toInt()
        val gapFrames = (0.06 * FIND_TONE_SAMPLE_RATE).toInt()
        val tailFrames = (0.55 * FIND_TONE_SAMPLE_RATE).toInt()
        val total = 3 * (2 * beepFrames + 2 * gapFrames) + tailFrames
        val samples = ShortArray(total)
        var pos = 0
        val fade = (0.004 * FIND_TONE_SAMPLE_RATE).toInt().coerceAtLeast(1)

        fun writeBeep(frequency: Double) {
            for (i in 0 until beepFrames) {
                val envelope = when {
                    i < fade -> i.toDouble() / fade
                    i > beepFrames - fade -> (beepFrames - i - 1).toDouble() / fade
                    else -> 1.0
                }
                val wave = 0.8 * sin(2.0 * PI * frequency * i / FIND_TONE_SAMPLE_RATE) +
                    0.2 * sin(2.0 * PI * frequency * 3 * i / FIND_TONE_SAMPLE_RATE)
                samples[pos++] = (0.75 * envelope * wave * Short.MAX_VALUE).toInt().toShort()
            }
        }

        repeat(3) {
            writeBeep(2700.0)
            pos += gapFrames
            writeBeep(3300.0)
            pos += gapFrames
        }
        // The tail is already zero-filled by ShortArray.
        return samples
    }

    /**
     * Re-read the state after an operation that the firmware does not announce
     * with a `0xC4` push (for example "reset to default").
     */
    private fun scheduleStateRefresh(delayMs: Long) {
        pollHandler.postDelayed({
            if (!device.isInitialized()) {
                return@postDelayed
            }
            try {
                sendCommand("state refresh", QCYProtocol.encodeGetAdvInfo(nextSn(), QCYProtocol.ADV_STATE_POLL_MASK))
                sendCommand("key table refresh", QCYProtocol.encodeGetKeySettings(nextSn()))
                sendCommand("EQ refresh", QCYProtocol.encodeGetEq(nextSn()))
                sendCommand("power-off timer refresh", QCYProtocol.encodeGetPowerOffTimer(nextSn()))
                sendCommand("disconnect power-off refresh", QCYProtocol.encodeGetDisconnectPowerOff(nextSn()))
            } catch (e: IOException) {
                LOG.warn("Failed to refresh state: {}", e.message)
            }
        }, delayMs)
    }

    override fun useAutoConnect(): Boolean = true

    private fun sendKeySettings(binding: QCYKeyBinding, action: QCYKeyAction) {
        val table = (keySettings ?: QCYProtocol.defaultKeySettings()).toMutableList()
        val index = table.indexOfFirst {
            it.keyNum == binding.side.keyNum && it.action == binding.gesture.action
        }
        if (index >= 0) {
            table[index] = table[index].copy(function = action.code)
        } else {
            table.add(
                QCYProtocol.KeySetting(
                    keyNum = binding.side.keyNum,
                    action = binding.gesture.action,
                    function = action.code,
                )
            )
        }
        keySettings = table

        sendCommand(
            "set ${binding.side.name.lowercase()} ${binding.gesture.name.lowercase()} to ${action.name.lowercase()}",
            QCYProtocol.encodeKeySettings(nextSn(), table),
        )
    }

    private fun nextSn(): Int = sn.getAndUpdate { (it + 1) and 0xFF }

    private fun write(builder: TransactionBuilder, bytes: ByteArray) {
        val characteristic = writeCharacteristic
        if (characteristic == null) {
            LOG.warn("Write characteristic not available")
            return
        }
        builder.write(characteristic, *bytes)
    }

    private fun sendCommand(taskName: String, bytes: ByteArray) {
        try {
            val builder = performInitialized(taskName)
            val characteristic = writeCharacteristic
            if (characteristic == null) {
                LOG.warn("Write characteristic not available for {}", taskName)
                return
            }
            builder.write(characteristic, *bytes).queue()
        } catch (e: IOException) {
            LOG.error("Failed to send: {}", taskName, e)
        }
    }

    companion object {
        private val LOG: Logger = LoggerFactory.getLogger(QCYDeviceSupport::class.java)

        /** State poll interval; the official app uses about three seconds. */
        private const val POLL_INTERVAL_MS = 5000L

        /** How long to wait for the EQ read before saving the slider values. */
        private const val EQ_SAVE_READ_TIMEOUT_MS = 3000L

        /** Give the audio link a moment to settle before re-applying the EQ. */
        private const val A2DP_EQ_REAPPLY_DELAY_MS = 1500L

        /** Gap between the flat reset write and the target curve write. */
        private const val EQ_FORCE_STEP_DELAY_MS = 500L

        private const val A2DP_STATE_CHANGED =
            "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED"

        private const val HEADSET_STATE_CHANGED =
            "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED"

        /** Sample rate for the generated find tone; 22.05 kHz keeps the buffer small. */
        private const val FIND_TONE_SAMPLE_RATE = 22050
    }
}
