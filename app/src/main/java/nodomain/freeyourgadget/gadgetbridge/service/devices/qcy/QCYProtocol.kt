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

import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEvent
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventBatteryInfo
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventUpdatePreferences
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventVersionInfo
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYAncMode
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYDisconnectPowerOff
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYEqCurve
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYEqPoint
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYEqPreset
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYKeyAction
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYKeyGesture
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYKeySide
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCY_EQ_BANDS
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.qcyEqBandPreferenceKey
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.qcyKeyPreferenceKey
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.BatteryState
import java.util.UUID

/**
 * JieLi RCSP protocol as spoken by the QCY T13 ANC2 (HT09, JL7006F6).
 *
 * The T13 ANC2 does *not* understand the QCY `FF ...` house protocol used by
 * the older ArcBuds HT07 generation (Quicky, Gadgetbridge #7119); sending such
 * frames makes the buds drop the GATT link. It speaks JieLi's RCSP framing
 * instead.
 *
 * Frame layout (no checksum):
 * ```
 * FE DC BA | flags(1) | cmd(1) | payloadLen(2, big-endian) | payload | EF
 * ```
 * Requests use `flags = 0xC0` ("request + response expected"). Responses use
 * `flags = 0x00` and their payload starts with `[status][opCodeSn]`. The device
 * may also push data with `flags = 0x80`, in which case the payload starts with
 * `[opCodeSn]` only.
 *
 * Every request carries an incrementing one-byte `opCodeSn`; reusing the same
 * serial makes the firmware silently ignore requests (observed on the T13 ANC2).
 *
 * Attribute ("ADV") payloads are TLV records where the first byte is the data
 * length *plus one*: `[dataLen + 1][type][data...]`.
 *
 * Verified against the device over BLE:
 * - battery: `CMD_ADV_GET_INFO` type 0, three bytes left/right/case,
 *   bit 7 = charging, bits 0-6 = percent. The case byte stays 0 while the
 *   case is not docked, and the official app does not expose a case gauge for
 *   this model; a zero case byte is therefore reported as "unknown".
 * - wear detection: `CMD_ADV_SETTINGS` type 8, 1 = on, 2 = off (note the
 *   inversion: the official app writes 1 when the switch is enabled)
 * - sleep mode: `CMD_ADV_SETTINGS` type 10, 1 = on, 2 = off
 * - game mode / low latency: `CMD_ADV_SETTINGS` type 5, 1 = normal, 2 = game
 * - device name: `CMD_ADV_SETTINGS` type 1 (UTF-8)
 * - power-off timer: vendor command `0x14` inside `CMD_CUSTOM`
 *   (`[14][04][minutes LE16][00][00]`, 0xFFFF = disabled)
 * - disconnect power-off: vendor command `0x1F` inside `CMD_CUSTOM`
 *   (`[1F][02][minutes LE16]`)
 * - ANC: `CMD_ADV_SETTINGS` type 11 (`ANC_VOICE`) with an 8-byte payload
 *   `[mode][7 parameter bytes]`, mode 1 = ANC, 2 = off, 3 = transparency
 *   (captured from the official QCY app; the generic SYS_INFO noise-mode
 *   attributes are not implemented by this firmware)
 * - touch gestures: `CMD_ADV_SETTINGS` type 2, a list of 3-byte records
 *   `[keyNum][action][function]`. keyNum 1 = left, 2 = right; action
 *   1 = single tap, 2 = double tap, 3 = triple tap, 4 = quadruple tap,
 *   5 = hold. The device also returns five reserved records per side
 *   (action 0x81..0x85, function 0x80) which must be preserved when writing
 *   the full table back. Function IDs 1-7 cover media, volume, voice assistant
 *   and game mode; on this firmware 10 cycles the ANC modes and 11/12/13 do
 *   nothing. See [QCYKeyAction].
 * - balance: `CMD_ADV_SETTINGS` type 12, one byte 0..100 with 50 = center
 *   (write round-trip verified; the generic header calls this attribute
 *   "assisted hearing", but the QCY app uses it for volume balance)
 * - ten-band equalizer: vendor command `0x20` inside RCSP command `0xFF`
 *   (`CMD_CUSTOM`), which otherwise carries QCY's legacy `[cmd][len][data]`
 *   protocol. Read it with the vendor request `FE 01 20`; writes carry
 *   `[20][len][saveIndex][masterGain x100][freq][gain x100][Q x100]` per
 *   band, all 16-bit values little-endian. The firmware does not implement
 *   the generic JieLi SYS_INFO equalizer attribute. See [encodeSetEq].
 * - firmware version: target-info attribute 5, two nibble-coded bytes
 *   (`03 40` -> `0.3.4.0`)
 * - `CMD_REQUEST_ADV_OP` (`0xC4`): unsolicited push sent when a setting was
 *   changed on the device itself (touch gesture); the official app re-reads
 *   the whole ADV state when it arrives.
 * - `CMD_ADV_SYS_OP` (`0xC5`): system operations `[op]`, where 1 restores the
 *   default settings and 2 deletes the pairing records.
 *
 * Despite early probing notes, the firmware does not drop an idle BLE control
 * link: it stays up and answering through at least 150 s of complete silence,
 * even without the ADV notify subscription. Observed "idle drops" were the
 * earbuds powering off a few minutes after the classic link went away (vendor
 * `0x1F`, five minutes on the tested device); after that they stop
 * advertising until a case cycle.
 */
object QCYProtocol {
    // The QCY control service is model-dependent: 0xA001 was observed on the
    // ArcBuds HT07 (Quicky, #7119), while the T13 ANC2 exposes 0xA002.
    val UUID_SERVICE_A001: UUID = UUID.fromString("0000a001-0000-1000-8000-00805f9b34fb")
    val UUID_SERVICE_A002: UUID = UUID.fromString("0000a002-0000-1000-8000-00805f9b34fb")
    // Characteristics are model-dependent as well: the ArcBuds HT07 uses
    // 00001001/00001002, the T13 ANC2 exposes 00000001/00000002 inside 0xA002.
    val UUID_CHARACTERISTIC_WRITE: UUID = UUID.fromString("00001001-0000-1000-8000-00805f9b34fb")
    val UUID_CHARACTERISTIC_NOTIFY: UUID = UUID.fromString("00001002-0000-1000-8000-00805f9b34fb")
    val UUID_CHARACTERISTIC_WRITE_ALT: UUID = UUID.fromString("00000001-0000-1000-8000-00805f9b34fb")
    val UUID_CHARACTERISTIC_NOTIFY_ALT: UUID = UUID.fromString("00000002-0000-1000-8000-00805f9b34fb")

    const val CMD_GET_TARGET_INFO = 0x03
    const val CMD_GET_SYS_INFO = 0x07
    const val CMD_SET_SYS_INFO = 0x08
    const val CMD_SYS_INFO_AUTO_UPDATE = 0x09
    const val CMD_ADV_SETTINGS = 0xC0
    const val CMD_ADV_GET_INFO = 0xC1
    const val CMD_ADV_DEVICE_NOTIFY = 0xC2
    const val CMD_ADV_NOTIFY_SETTINGS = 0xC3
    /** ADV system operation: `[op]`, see [ADV_SYS_OP_RESTORE] and friends. */
    const val CMD_ADV_SYS_OP = 0xC5

    /**
     * Unsolicited push the firmware sends when a setting was changed on the
     * device itself (for example a mode toggled with a touch gesture). The
     * official app answers it by re-reading the whole ADV state; the payload
     * can be ignored. Gadgetbridge treats it as "state changed, re-poll".
     */
    const val CMD_REQUEST_ADV_OP = 0xC4

    /** Vendor command tunnel: QCY's legacy `[cmd][len][data]` protocol inside RCSP. */
    const val CMD_CUSTOM = 0xFF

    /** Vendor command id for the ten-band equalizer profile (music EQ). */
    const val CUSTOM_CMD_EQ = 0x20

    /** Vendor command id for the "power off after N minutes" timer. */
    const val CUSTOM_CMD_POWER_OFF_TIMER = 0x14

    /**
     * Vendor command id for "power off N minutes after the Bluetooth link
     * drops" (five minutes on the tested device). When it fires the earbuds
     * power off completely and stop advertising until a case cycle — during
     * testing this masqueraded as an "idle BLE link drop".
     */
    const val CUSTOM_CMD_DISCONNECT_POWER_OFF = 0x1F

    /** ADV system operation values carried by [CMD_ADV_SYS_OP]. */
    const val ADV_SYS_OP_RESTORE = 1
    const val ADV_SYS_OP_CLEAR_PAIR = 2
    const val ADV_SYS_OP_FACTORY_RESET = 3

    /** "Public" function for system-info attributes. */
    const val FUNC_PUBLIC = 0xFF

    const val SYS_ATTR_BATTERY = 0
    const val SYS_ATTR_VOLUME = 1
    const val SYS_ATTR_EQ = 4
    const val SYS_ATTR_CURRENT_NOISE_MODE = 13
    const val SYS_ATTR_ALL_NOISE_MODE = 14

    const val ADV_TYPE_BATTERY = 0
    const val ADV_TYPE_DEVICE_NAME = 1
    const val ADV_TYPE_KEY_SETTINGS = 2
    const val ADV_TYPE_WORK_MODE = 5

    /**
     * Sleep/sleeping mode (the official app calls it "Sleeping Mode"): touch
     * controls are disabled until the earbuds are put back into the case.
     * `1 = on`, `2 = off` (verified: writing 1 makes the switch turn on).
     */
    const val ADV_TYPE_SLEEP_MODE = 10
    const val ADV_TYPE_ANC_VOICE = 11

    /** Sound channel balance, 0..100 with 50 = center (verified round-trip). */
    const val ADV_TYPE_BALANCE = 12
    const val ADV_BALANCE_CENTER = 50

    /** ADV mask values for [encodeGetAdvInfo]. */
    const val ADV_MASK_BATTERY = 0x00000001
    const val ADV_MASK_DEVICE_NAME = 0x00000002
    const val ADV_MASK_KEY_SETTINGS = 0x00000004
    const val ADV_MASK_WORK_MODE = 0x00000020
    const val ADV_MASK_IN_EAR = 0x00000100
    const val ADV_MASK_SLEEP_MODE = 0x00000400
    const val ADV_MASK_ANC_VOICE = 0x00000800
    const val ADV_MASK_BALANCE = 0x00001000

    /**
     * Everything worth polling: battery, device name, work mode, in-ear
     * detection, sleep mode, ANC and balance. The same set the official app
     * refreshes, plus the device name so a rename done elsewhere is reflected
     * when the settings screen is reopened. Battery changes are never pushed,
     * so polling this mask is the only way to see them; link survival does
     * not depend on it (the firmware keeps idle links up indefinitely).
     */
    const val ADV_STATE_POLL_MASK =
        ADV_MASK_BATTERY or ADV_MASK_DEVICE_NAME or ADV_MASK_WORK_MODE or
            ADV_MASK_IN_EAR or ADV_MASK_SLEEP_MODE or ADV_MASK_ANC_VOICE or
            ADV_MASK_BALANCE

    const val WORK_MODE_NORMAL = 1
    const val WORK_MODE_GAME = 2

    /** Sleep mode values: `1 = on`, `2 = off`. */
    const val SLEEP_MODE_ON = 1
    const val SLEEP_MODE_OFF = 2

    /** Power-off timer: `0` powers off now, `0xFFFF` disables the timer. */
    const val POWER_OFF_TIMER_DISABLED = 0xFFFF
    const val POWER_OFF_TIMER_MAX = 240

    const val ANC_OFF = 2
    const val ANC_ON = 1
    const val ANC_TRANSPARENCY = 3

    /** Equalizer band gain limits in dB; the firmware clamps at +/-12.7. */
    const val EQ_GAIN_MIN = -12
    const val EQ_GAIN_MAX = 12

    /**
     * Slot written for an unnamed "currently in use" custom curve. Ids 1..127
     * have been observed while vendor-app presets were active, 129..254 while
     * its saved custom curves were active (the earbuds only ever store the
     * active curve).
     */
    const val EQ_SAVE_INDEX_CUSTOM = 128

    /** First/last slot used by the official app for its saved custom curves. */
    const val EQ_SAVE_INDEX_SAVED_FIRST = 129
    const val EQ_SAVE_INDEX_SAVED_LAST = 254

    /**
     * Transient slot. Writing a curve with this index applies it without
     * leaving it associated with a saved slot; useful for forcing a re-apply
     * after the earbuds have been in the case.
     */
    const val EQ_SAVE_INDEX_TRANSIENT = 255

    /** Preset slot the firmware uses for its tuned "QCY default" curve. */
    const val EQ_SAVE_INDEX_FACTORY = 1

    /**
     * Battery indices. Only left and right are exposed by the coordinator; the
     * case byte is decoded for the dock/undock EQ trigger because this firmware
     * never reports a real case level.
     */
    const val BATTERY_INDEX_LEFT = 0
    const val BATTERY_INDEX_RIGHT = 1
    const val BATTERY_INDEX_CASE = 2

    const val FLAG_RESPONSE = 0x00
    const val FLAG_REQUEST = 0xC0
    const val FLAG_PUSH = 0x80

    private const val SOF_0 = 0xFE.toByte()
    private const val SOF_1 = 0xDC.toByte()
    private const val SOF_2 = 0xBA.toByte()
    private const val EOF = 0xEF.toByte()
    private const val MAX_PAYLOAD = 4096

    /** One decoded RCSP frame. */
    data class Frame(val flag: Int, val cmd: Int, val payload: ByteArray)

    /** One `[keyNum][action][function]` record from ADV attribute 2. */
    data class KeySetting(val keyNum: Int, val action: Int, val function: Int)

    /**
     * One equalizer filter band as stored by the firmware. [gainHundredths]
     * is the gain in hundredths of a dB and [qHundredths] is the filter Q in
     * hundredths; both are scaled by 100 on the wire as signed resp. unsigned
     * little-endian 16-bit values.
     */
    data class EqBand(val frequency: Int, val gainHundredths: Int, val qHundredths: Int) {
        /** Rounded dB value, as shown by the sliders. */
        val gain: Int
            get() = Math.round(gainHundredths / 100.0).toInt()
    }

    /**
     * The equalizer profile reported by the device. [saveIndex] mirrors the
     * slot last written to the earbuds (a vendor-app preset id, or 128 for a
     * custom curve); [masterGainHundredths] is the overall attenuation in
     * hundredths of dB that keeps boosted curves from clipping. Bands with
     * 0 dB gain are not stored by the firmware, so [bands] usually holds only
     * a few entries.
     */
    data class EqState(
        val saveIndex: Int,
        val masterGainHundredths: Int,
        val bands: List<EqBand>,
    ) {
        /** The gain in dB set for [frequency], or 0 when the band is not stored. */
        fun gainFor(frequency: Int): Int =
            bands.find { it.frequency == frequency }?.gain ?: 0

        /** This profile as a persistable curve, keeping the exact gains and Qs. */
        fun toCurve(): QCYEqCurve = QCYEqCurve(
            points = bands.map { QCYEqPoint(it.frequency, it.gainHundredths, it.qHundredths) },
            masterGainHundredths = masterGainHundredths,
        )
    }

    fun encodeFrame(cmd: Int, payload: ByteArray, sn: Int): ByteArray {
        // The one-byte opCodeSn is part of the payload, so it counts toward len.
        val len = payload.size + 1
        return byteArrayOf(
            SOF_0, SOF_1, SOF_2,
            FLAG_REQUEST.toByte(),
            cmd.toByte(),
            (len shr 8).toByte(),
            len.toByte(),
            sn.toByte(),
        ) + payload + byteArrayOf(EOF)
    }

    /** TLV record: `[dataLen + 1][type][data]`. */
    fun encodeAttribute(type: Int, data: ByteArray): ByteArray =
        byteArrayOf((data.size + 1).toByte(), type.toByte()) + data

    fun encodeGetTargetInfo(sn: Int): ByteArray =
        encodeFrame(CMD_GET_TARGET_INFO, byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x00), sn)

    fun encodeGetSysInfo(sn: Int, function: Int = FUNC_PUBLIC, mask: Int): ByteArray =
        encodeFrame(
            CMD_GET_SYS_INFO,
            byteArrayOf(
                function.toByte(),
                (mask ushr 24).toByte(),
                (mask ushr 16).toByte(),
                (mask ushr 8).toByte(),
                mask.toByte(),
            ),
            sn,
        )

    fun encodeGetBattery(sn: Int): ByteArray =
        encodeGetSysInfo(sn, mask = 1 shl SYS_ATTR_BATTERY)

    fun encodeGetAdvInfo(sn: Int, mask: Int): ByteArray =
        encodeFrame(
            CMD_ADV_GET_INFO,
            byteArrayOf(
                (mask ushr 24).toByte(),
                (mask ushr 16).toByte(),
                (mask ushr 8).toByte(),
                mask.toByte(),
            ),
            sn,
        )

    fun encodeGetKeySettings(sn: Int): ByteArray =
        encodeGetAdvInfo(sn, ADV_MASK_KEY_SETTINGS)

    fun encodeSetAdvInfo(sn: Int, type: Int, data: ByteArray): ByteArray =
        encodeFrame(CMD_ADV_SETTINGS, encodeAttribute(type, data), sn)

    fun encodeSetSysInfo(sn: Int, type: Int, data: ByteArray, function: Int = FUNC_PUBLIC): ByteArray =
        encodeFrame(CMD_SET_SYS_INFO, byteArrayOf(function.toByte()) + encodeAttribute(type, data), sn)

    /**
     * ANC live switch. The official app writes an 8-byte payload to ADV
     * attribute 11: the mode byte followed by seven zero parameter bytes.
     * The generic `SYS_INFO` noise-mode attribute (13) is not implemented by
     * this firmware, so it must not be used.
     */
    fun encodeAncMode(sn: Int, mode: QCYAncMode): ByteArray {
        val data = ByteArray(8)
        data[0] = mode.code.toByte()
        return encodeSetAdvInfo(sn, ADV_TYPE_ANC_VOICE, data)
    }

    fun encodeGameMode(sn: Int, enabled: Boolean): ByteArray =
        encodeSetAdvInfo(sn, ADV_TYPE_WORK_MODE, byteArrayOf((if (enabled) WORK_MODE_GAME else WORK_MODE_NORMAL).toByte()))

    /**
     * Sound channel balance. [balance] is -50 (full left) to 50 (full right);
     * 0 maps to the device's center value 50.
     */
    fun encodeSetBalance(sn: Int, balance: Int): ByteArray =
        encodeSetAdvInfo(
            sn,
            ADV_TYPE_BALANCE,
            byteArrayOf((ADV_BALANCE_CENTER + balance.coerceIn(-50, 50)).toByte()),
        )

    /**
     * Read the current equalizer profile: vendor command `FE 01 20` inside the
     * RCSP custom tunnel. The response echoes command `0x20` with the profile.
     */
    fun encodeGetEq(sn: Int): ByteArray =
        encodeFrame(CMD_CUSTOM, byteArrayOf(0xFE.toByte(), 0x01, CUSTOM_CMD_EQ.toByte()), sn)

    /**
     * Write a full equalizer profile as vendor command `0x20`. The layout
     * (captured from the official app and verified against the device) is
     * `[20][len][saveIndex][masterGain x100 LE16][freq LE16][gain x100 LE16][Q x100 LE16]...`.
     */
    fun encodeSetEq(sn: Int, saveIndex: Int, masterGainHundredths: Int, bands: List<EqBand>): ByteArray {
        var data = byteArrayOf(
            CUSTOM_CMD_EQ.toByte(),
            (3 + bands.size * 6).toByte(),
            saveIndex.toByte(),
        ) + shortLE(masterGainHundredths)
        for (band in bands) {
            data += shortLE(band.frequency) +
                shortLE(band.gainHundredths.coerceIn(EQ_GAIN_MIN * 100, EQ_GAIN_MAX * 100)) +
                shortLE(band.qHundredths)
        }
        return encodeFrame(CMD_CUSTOM, data, sn)
    }

    /**
     * Build a profile write from one gain in dB per band of [QCY_EQ_BANDS],
     * skipping flat bands the way the official app does. The overall master
     * gain mirrors the app's clipping protection: it counteracts the largest
     * positive boost.
     */
    @JvmOverloads
    fun encodeSetEqFromGains(
        sn: Int,
        gains: List<Int>,
        saveIndex: Int = EQ_SAVE_INDEX_CUSTOM,
    ): ByteArray {
        val clamped = gains.map { it.coerceIn(EQ_GAIN_MIN, EQ_GAIN_MAX) }
        val bands = QCY_EQ_BANDS
            .mapIndexed { index, band ->
                EqBand(band.frequency, clamped.getOrElse(index) { 0 } * 100, band.qHundredths)
            }
            .filter { it.gainHundredths != 0 }
        val boost = (clamped.maxOrNull() ?: 0).coerceAtLeast(0)
        return encodeSetEq(sn, saveIndex, -boost * 100, bands)
    }

    /**
     * Write a curve captured from the device (or one of the built-in curves
     * that carries exact Q values). The explicit master gain is preserved when
     * present, so re-applying a factory or imported preset reproduces it
     * exactly instead of recalculating the attenuation.
     */
    fun encodeSetEqCurve(sn: Int, saveIndex: Int, curve: QCYEqCurve): ByteArray {
        val bands = curve.points
            .filter { it.gainHundredths != 0 }
            .map { EqBand(it.frequency, it.gainHundredths, it.qHundredths) }
        val masterGain = curve.masterGainHundredths
            ?: -((curve.points.maxOfOrNull { it.gainHundredths } ?: 0).coerceAtLeast(0))
        return encodeSetEq(sn, saveIndex, masterGain, bands)
    }

    private fun shortLE(value: Int): ByteArray =
        byteArrayOf(value.toByte(), (value ushr 8).toByte())

    /**
     * Sleep mode: touch controls are banned until the earbuds are placed back
     * into the charging case. `1 = on`, `2 = off`.
     */
    fun encodeSleepMode(sn: Int, enabled: Boolean): ByteArray =
        encodeSetAdvInfo(sn, ADV_TYPE_SLEEP_MODE, byteArrayOf((if (enabled) SLEEP_MODE_ON else SLEEP_MODE_OFF).toByte()))

    /**
     * Rename the earbuds. This is ADV attribute 1 (device name), not the
     * vendor `0x18` command used by the newer JieLi family.
     */
    fun encodeSetDeviceName(sn: Int, name: String): ByteArray =
        encodeSetAdvInfo(sn, ADV_TYPE_DEVICE_NAME, name.toByteArray(Charsets.UTF_8))

    /** Read the "power off after N minutes" timer: vendor command `FE 01 14`. */
    fun encodeGetPowerOffTimer(sn: Int): ByteArray =
        encodeFrame(CMD_CUSTOM, byteArrayOf(0xFE.toByte(), 0x01, CUSTOM_CMD_POWER_OFF_TIMER.toByte()), sn)

    /**
     * Set the "power off after N minutes" timer. The payload is
     * `[14][04][minutes LE16][00][00]`; 0 powers off immediately and 0xFFFF
     * disables the timer.
     */
    fun encodeSetPowerOffTimer(sn: Int, minutes: Int): ByteArray {
        val value = if (minutes <= 0) {
            0
        } else {
            minutes.coerceAtMost(POWER_OFF_TIMER_MAX)
        }
        return encodeFrame(
            CMD_CUSTOM,
            byteArrayOf(
                CUSTOM_CMD_POWER_OFF_TIMER.toByte(),
                0x04,
                value.toByte(),
                (value ushr 8).toByte(),
                0x00,
                0x00,
            ),
            sn,
        )
    }

    /** Disable the "power off after N minutes" timer. */
    fun encodeDisablePowerOffTimer(sn: Int): ByteArray =
        encodeFrame(
            CMD_CUSTOM,
            byteArrayOf(
                CUSTOM_CMD_POWER_OFF_TIMER.toByte(),
                0x04,
                0xFF.toByte(),
                0xFF.toByte(),
                0x00,
                0x00,
            ),
            sn,
        )

    /** Read the "power off N minutes after disconnect" value: vendor command `FE 01 1F`. */
    fun encodeGetDisconnectPowerOff(sn: Int): ByteArray =
        encodeFrame(CMD_CUSTOM, byteArrayOf(0xFE.toByte(), 0x01, CUSTOM_CMD_DISCONNECT_POWER_OFF.toByte()), sn)

    /** Set the "power off N minutes after disconnect" value; `0` disables it. */
    fun encodeSetDisconnectPowerOff(sn: Int, minutes: Int): ByteArray {
        val value = minutes.coerceIn(0, POWER_OFF_TIMER_MAX)
        return encodeFrame(
            CMD_CUSTOM,
            byteArrayOf(
                CUSTOM_CMD_DISCONNECT_POWER_OFF.toByte(),
                0x02,
                value.toByte(),
                (value ushr 8).toByte(),
            ),
            sn,
        )
    }

    /**
     * ADV system operation: `[op]` inside RCSP command `0xC5`.
     * 1 = restore settings (reset to default), 2 = delete pairing records,
     * 3 = factory reset.
     */
    fun encodeAdvSysOp(sn: Int, op: Int): ByteArray =
        encodeFrame(CMD_ADV_SYS_OP, byteArrayOf(op.toByte()), sn)

    /**
     * Full touch-gesture table. The firmware expects the complete list, not a
     * single record, so callers must pass every record they want to keep
     * (including the reserved `0x81..0x85` records per side).
     */
    fun encodeKeySettings(sn: Int, settings: List<KeySetting>): ByteArray {
        val data = ByteArray(settings.size * 3)
        var offset = 0
        for (setting in settings) {
            data[offset++] = setting.keyNum.toByte()
            data[offset++] = setting.action.toByte()
            data[offset++] = setting.function.toByte()
        }
        return encodeSetAdvInfo(sn, ADV_TYPE_KEY_SETTINGS, data)
    }

    /** Enable (1) or disable (0) unsolicited ADV notifications (battery etc.). */
    fun encodeAdvNotify(sn: Int, enabled: Boolean): ByteArray =
        encodeFrame(CMD_ADV_NOTIFY_SETTINGS, byteArrayOf((if (enabled) 1 else 0).toByte()), sn)

    /**
     * Streaming frame decoder. Notifications can be split across several ATT
     * packets and several frames can share one packet, so bytes must be
     * buffered until a complete `FE DC BA ... EF` frame is available.
     */
    class FrameDecoder {
        private var buffer = ByteArray(0)

        fun reset() {
            buffer = ByteArray(0)
        }

        fun append(chunk: ByteArray): List<Frame> {
            if (chunk.isEmpty()) {
                return emptyList()
            }
            buffer += chunk
            val frames = mutableListOf<Frame>()

            while (true) {
                val start = indexOfMagic()
                if (start < 0) {
                    // Keep the last two bytes: they may be the start of the magic.
                    if (buffer.size > 2) {
                        buffer = buffer.copyOfRange(buffer.size - 2, buffer.size)
                    }
                    break
                }
                if (start > 0) {
                    buffer = buffer.copyOfRange(start, buffer.size)
                }
                if (buffer.size < 7) {
                    break
                }

                val len = ((buffer[5].toInt() and 0xFF) shl 8) or (buffer[6].toInt() and 0xFF)
                if (len > MAX_PAYLOAD) {
                    buffer = buffer.copyOfRange(1, buffer.size)
                    continue
                }

                val total = 7 + len + 1
                if (buffer.size < total) {
                    break
                }
                if (buffer[total - 1] != EOF) {
                    buffer = buffer.copyOfRange(1, buffer.size)
                    continue
                }

                frames.add(
                    Frame(
                        flag = buffer[3].toInt() and 0xFF,
                        cmd = buffer[4].toInt() and 0xFF,
                        payload = buffer.copyOfRange(7, 7 + len),
                    )
                )
                buffer = buffer.copyOfRange(total, buffer.size)
            }
            return frames
        }

        private fun indexOfMagic(): Int {
            for (i in 0..buffer.size - 3) {
                if (buffer[i] == SOF_0 && buffer[i + 1] == SOF_1 && buffer[i + 2] == SOF_2) {
                    return i
                }
            }
            return -1
        }
    }

    /** Decode a frame into device events. Unknown commands and errors are ignored. */
    fun decodeResponse(frame: Frame): List<GBDeviceEvent> {
        val data = payloadData(frame) ?: return emptyList()

        return when (frame.cmd) {
            CMD_GET_TARGET_INFO -> decodeTargetInfo(data)
            CMD_GET_SYS_INFO, CMD_SYS_INFO_AUTO_UPDATE -> decodeSysInfo(data)
            CMD_ADV_GET_INFO, CMD_ADV_DEVICE_NOTIFY -> decodeAdvInfo(data)
            CMD_CUSTOM -> decodeCustom(data)
            else -> emptyList()
        }
    }

    /**
     * Extract the equalizer profile from a custom-command frame, if it contains
     * one. Used for the read response as well as for unsolicited echoes.
     */
    fun eqStateFromFrame(frame: Frame): EqState? {
        if (frame.cmd != CMD_CUSTOM) {
            return null
        }
        val data = payloadData(frame) ?: return null
        if (data.size < 2 || (data[0].toInt() and 0xFF) != CUSTOM_CMD_EQ) {
            return null
        }
        return parseEqBody(data.copyOfRange(2, data.size))
    }

    /** Parse the profile after the `[cmd][len]` prefix: `[saveIndex][masterGain][bands]`. */
    private fun parseEqBody(body: ByteArray): EqState? {
        if (body.size < 3) {
            return null
        }
        val bands = mutableListOf<EqBand>()
        var offset = 3
        while (offset + 6 <= body.size) {
            bands.add(
                EqBand(
                    frequency = ushortLEAt(body, offset),
                    gainHundredths = shortLEAt(body, offset + 2),
                    qHundredths = ushortLEAt(body, offset + 4),
                ),
            )
            offset += 6
        }
        return EqState(
            saveIndex = body[0].toInt() and 0xFF,
            masterGainHundredths = shortLEAt(body, 1),
            bands = bands,
        )
    }

    /** Signed little-endian 16-bit at [offset]. */
    private fun shortLEAt(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) or (data[offset + 1].toInt() shl 8)).toShort().toInt()

    /** Unsigned little-endian 16-bit at [offset]. */
    private fun ushortLEAt(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)

    /** Vendor commands tunneled in RCSP command `0xFF`. */
    private fun decodeCustom(data: ByteArray): List<GBDeviceEvent> {
        if (data.size < 2) {
            return emptyList()
        }

        return when (data[0].toInt() and 0xFF) {
            CUSTOM_CMD_EQ -> {
                val state = parseEqBody(data.copyOfRange(2, data.size)) ?: return emptyList()
                val gains = QCY_EQ_BANDS.map { state.gainFor(it.frequency) }
                val updates = mutableMapOf<String, Any>()
                QCY_EQ_BANDS.forEachIndexed { index, band ->
                    updates[band.preferenceKey] = gains[index]
                }
                updates[DeviceSettingsPreferenceConst.PREF_QCY_EQ_PRESET] =
                    QCYEqPreset.forGains(gains).name.lowercase()
                updates[DeviceSettingsPreferenceConst.PREF_QCY_EQ_MASTER_GAIN] =
                    state.masterGainHundredths
                listOf(GBDeviceEventUpdatePreferences(updates))
            }

            CUSTOM_CMD_POWER_OFF_TIMER -> {
                // [cmd][len][powerTime LE16][curTime LE16]
                if (data.size < 4) {
                    return emptyList()
                }
                val powerTime = ushortLEAt(data, 2)
                val minutes = if (powerTime == POWER_OFF_TIMER_DISABLED) {
                    0
                } else {
                    powerTime.coerceIn(0, POWER_OFF_TIMER_MAX)
                }
                listOf(
                    GBDeviceEventUpdatePreferences(
                        DeviceSettingsPreferenceConst.PREF_QCY_POWER_OFF_TIMER,
                        minutes,
                    )
                )
            }

            CUSTOM_CMD_DISCONNECT_POWER_OFF -> {
                // [cmd][len][minutes LE16]
                if (data.size < 4) {
                    return emptyList()
                }
                val minutes = ushortLEAt(data, 2)
                val option = QCYDisconnectPowerOff.fromMinutes(minutes) ?: return emptyList()
                listOf(
                    GBDeviceEventUpdatePreferences(
                        DeviceSettingsPreferenceConst.PREF_QCY_DISCONNECT_POWER_OFF,
                        option.name.lowercase(),
                    )
                )
            }

            else -> emptyList()
        }
    }

    /**
     * Extract the touch-gesture table from an ADV frame, if it contains one.
     * Used by the device support to keep a writable copy of the reserved
     * records, which are not exposed in the UI.
     */
    fun keySettingsFromFrame(frame: Frame): List<KeySetting>? {
        if (frame.cmd != CMD_ADV_GET_INFO && frame.cmd != CMD_ADV_DEVICE_NOTIFY) {
            return null
        }
        val data = payloadData(frame) ?: return null
        val keyData = parseAttributes(data)[ADV_TYPE_KEY_SETTINGS] ?: return null
        return parseKeySettings(keyData)
    }

    /**
     * Strip the RCSP status/opcode wrapper and return the ADV attribute data.
     * Returns null for error responses.
     */
    private fun payloadData(frame: Frame): ByteArray? {
        val payload = frame.payload
        if (payload.size < 2) {
            return null
        }

        return when (frame.flag) {
            FLAG_PUSH -> payload.copyOfRange(1, payload.size)
            FLAG_RESPONSE -> {
                val status = payload[0].toInt() and 0xFF
                if (status != 0) {
                    null
                } else {
                    payload.copyOfRange(2, payload.size)
                }
            }
            else -> null
        }
    }

    private fun decodeTargetInfo(data: ByteArray): List<GBDeviceEvent> {
        val attributes = parseAttributes(data)
        val numericVersion = attributes[5]
        val projectName = attributes[0x0C]?.toString(Charsets.UTF_8)?.trim()

        // Attribute 5 is nibble-coded, e.g. `03 40` -> 0.3.4.0 - the same
        // string the official app shows on its device information page.
        val version = when {
            numericVersion != null && numericVersion.size >= 2 -> {
                val raw = ((numericVersion[0].toInt() and 0xFF) shl 8) or (numericVersion[1].toInt() and 0xFF)
                "${raw ushr 12 and 0xF}.${raw ushr 8 and 0xF}.${raw ushr 4 and 0xF}.${raw and 0xF}"
            }
            !projectName.isNullOrEmpty() -> projectName
            else -> return emptyList()
        }

        return listOf(GBDeviceEventVersionInfo().apply { fwVersion = version })
    }

    private fun decodeSysInfo(data: ByteArray): List<GBDeviceEvent> {
        if (data.isEmpty()) {
            return emptyList()
        }
        // data[0] is the function; the remaining bytes are attribute TLVs.
        // Battery is taken from the ADV channel, which carries left/right/case
        // separately; the sys-info battery attribute is only an aggregate.
        return emptyList()
    }

    private fun decodeAdvInfo(data: ByteArray): List<GBDeviceEvent> {
        val attributes = parseAttributes(data)
        val events = mutableListOf<GBDeviceEvent>()

        attributes[ADV_TYPE_BATTERY]?.let { battery ->
            if (battery.size >= 3) {
                events.add(batteryEvent(BATTERY_INDEX_LEFT, battery[0]))
                events.add(batteryEvent(BATTERY_INDEX_RIGHT, battery[1]))
                events.add(batteryEvent(BATTERY_INDEX_CASE, battery[2]))
            }
        }

        val preferenceUpdates = mutableMapOf<String, Any>()

        attributes[ADV_TYPE_WORK_MODE]?.firstOrNull()?.let { raw ->
            when (raw.toInt() and 0xFF) {
                WORK_MODE_NORMAL -> preferenceUpdates[DeviceSettingsPreferenceConst.PREF_HEADPHONES_LOW_LATENCY] = false
                WORK_MODE_GAME -> preferenceUpdates[DeviceSettingsPreferenceConst.PREF_HEADPHONES_LOW_LATENCY] = true
            }
        }

        attributes[ADV_TYPE_DEVICE_NAME]?.let { name ->
            val decoded = name.toString(Charsets.UTF_8).trimEnd('\u0000')
            if (decoded.isNotEmpty()) {
                preferenceUpdates[DeviceSettingsPreferenceConst.PREF_QCY_DEVICE_NAME] = decoded
            }
        }

        attributes[ADV_TYPE_SLEEP_MODE]?.firstOrNull()?.let { raw ->
            when (raw.toInt() and 0xFF) {
                SLEEP_MODE_ON -> preferenceUpdates[DeviceSettingsPreferenceConst.PREF_QCY_SLEEP_MODE] = true
                SLEEP_MODE_OFF -> preferenceUpdates[DeviceSettingsPreferenceConst.PREF_QCY_SLEEP_MODE] = false
            }
        }

        attributes[ADV_TYPE_ANC_VOICE]?.firstOrNull()?.let { raw ->
            QCYAncMode.fromCodeOrNull(raw.toInt() and 0xFF)?.let { mode ->
                preferenceUpdates[DeviceSettingsPreferenceConst.PREF_QCY_ANC_MODE] = mode.name.lowercase()
            }
        }

        attributes[ADV_TYPE_BALANCE]?.firstOrNull()?.let { raw ->
            preferenceUpdates[DeviceSettingsPreferenceConst.PREF_QCY_BALANCE] =
                (raw.toInt() and 0xFF) - ADV_BALANCE_CENTER
        }

        attributes[ADV_TYPE_KEY_SETTINGS]?.let { keyData ->
            for (setting in parseKeySettings(keyData)) {
                val side = QCYKeySide.entries.find { it.keyNum == setting.keyNum } ?: continue
                val gesture = QCYKeyGesture.entries.find { it.action == setting.action } ?: continue
                val action = QCYKeyAction.fromCode(setting.function) ?: continue
                preferenceUpdates[qcyKeyPreferenceKey(side, gesture)] = action.name.lowercase()
            }
        }

        if (preferenceUpdates.isNotEmpty()) {
            events.add(GBDeviceEventUpdatePreferences(preferenceUpdates))
        }

        return events
    }

    /** Parse the concatenated `[keyNum][action][function]` records of ADV type 2. */
    fun parseKeySettings(data: ByteArray): List<KeySetting> {
        val settings = mutableListOf<KeySetting>()
        var offset = 0
        while (offset + 3 <= data.size) {
            settings.add(
                KeySetting(
                    keyNum = data[offset].toInt() and 0xFF,
                    action = data[offset + 1].toInt() and 0xFF,
                    function = data[offset + 2].toInt() and 0xFF,
                )
            )
            offset += 3
        }
        return settings
    }

    /**
     * Fallback key table used before the device has reported its own. It
     * matches the factory defaults observed on the T13 ANC2 and preserves the
     * reserved records.
     */
    fun defaultKeySettings(): List<KeySetting> = buildList {
        add(KeySetting(QCYKeySide.LEFT.keyNum, QCYKeyGesture.SINGLE.action, QCYKeyAction.VOLUME_UP.code))
        add(KeySetting(QCYKeySide.RIGHT.keyNum, QCYKeyGesture.SINGLE.action, QCYKeyAction.VOLUME_DOWN.code))
        add(KeySetting(QCYKeySide.LEFT.keyNum, QCYKeyGesture.DOUBLE.action, QCYKeyAction.PLAY_PAUSE.code))
        add(KeySetting(QCYKeySide.RIGHT.keyNum, QCYKeyGesture.DOUBLE.action, QCYKeyAction.PLAY_PAUSE.code))
        add(KeySetting(QCYKeySide.LEFT.keyNum, QCYKeyGesture.TRIPLE.action, QCYKeyAction.VOICE_ASSISTANT.code))
        add(KeySetting(QCYKeySide.RIGHT.keyNum, QCYKeyGesture.TRIPLE.action, QCYKeyAction.NEXT.code))
        add(KeySetting(QCYKeySide.LEFT.keyNum, QCYKeyGesture.QUADRUPLE.action, QCYKeyAction.NONE.code))
        add(KeySetting(QCYKeySide.RIGHT.keyNum, QCYKeyGesture.QUADRUPLE.action, QCYKeyAction.NONE.code))
        add(KeySetting(QCYKeySide.LEFT.keyNum, QCYKeyGesture.HOLD.action, QCYKeyAction.GAME_MODE.code))
        add(KeySetting(QCYKeySide.RIGHT.keyNum, QCYKeyGesture.HOLD.action, QCYKeyAction.ANC_CYCLE.code))
        // Reserved records reported by the device; keep function 0x80.
        for (action in 0x81..0x85) {
            add(KeySetting(QCYKeySide.LEFT.keyNum, action, 0x80))
            add(KeySetting(QCYKeySide.RIGHT.keyNum, action, 0x80))
        }
    }

    /** Parse a `[dataLen + 1][type][data]` stream into type -> data. */
    private fun parseAttributes(data: ByteArray): Map<Int, ByteArray> {
        val attributes = mutableMapOf<Int, ByteArray>()
        var offset = 0
        while (offset < data.size) {
            val first = data[offset].toInt() and 0xFF
            val size = first + 1
            if (first < 1 || offset + size > data.size) {
                break
            }
            val type = data[offset + 1].toInt() and 0xFF
            attributes[type] = data.copyOfRange(offset + 2, offset + size)
            offset += size
        }
        return attributes
    }

    private fun batteryEvent(index: Int, raw: Byte): GBDeviceEventBatteryInfo {
        val value = raw.toInt() and 0xFF
        val charging = value and 0x80 != 0
        val level = value and 0x7F
        // A connected earbud never reports 0%; the case reports 0 when it is
        // not docked, so treat 0 as "unknown" rather than 0%.
        val unknown = level == 0 && !charging

        return GBDeviceEventBatteryInfo().apply {
            batteryIndex = index
            this.level = if (unknown) GBDevice.BATTERY_UNKNOWN.toInt() else level
            state = when {
                charging -> BatteryState.BATTERY_CHARGING
                unknown -> BatteryState.UNKNOWN
                else -> BatteryState.BATTERY_NORMAL
            }
        }
    }
}
