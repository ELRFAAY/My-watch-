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
package nodomain.freeyourgadget.gadgetbridge.service.devices.qcy;

import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEvent;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventBatteryInfo;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventUpdatePreferences;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventVersionInfo;
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst;
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYAncMode;
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYDisconnectPowerOff;
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYEqPreset;
import nodomain.freeyourgadget.gadgetbridge.devices.qcy.QCYKeyAction;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.model.BatteryState;

public class QCYProtocolTest {

    private static final byte[] TARGET_INFO_FRAME = new byte[]{
            (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, 0x03, 0x00, 0x06, 0x74,
            (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x00, (byte) 0xEF
    };

    private static final byte[] ADV_BATTERY_FRAME = new byte[]{
            (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, 0x00, (byte) 0xC1, 0x00, 0x07, 0x00, 0x74,
            0x04, 0x00, (byte) 0x85, 0x64, 0x42, (byte) 0xEF
    };

    @Test
    public void encodeFraming() {
        // Verified against the T13 ANC2: FE DC BA | C0 | cmd | len(BE) | sn | params | EF
        Assert.assertArrayEquals(
                TARGET_INFO_FRAME,
                QCYProtocol.INSTANCE.encodeGetTargetInfo(0x74));
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, 0x07, 0x00, 0x06, 0x75,
                        (byte) 0xFF, 0x00, 0x00, 0x00, 0x01, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeGetBattery(0x75));
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xC1, 0x00, 0x05, 0x7A,
                        0x00, 0x00, 0x00, 0x01, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeGetAdvInfo(0x7A, QCYProtocol.ADV_MASK_BATTERY));
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xC1, 0x00, 0x05, 0x7B,
                        0x00, 0x00, 0x00, 0x04, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeGetKeySettings(0x7B));
    }

    @Test
    public void encodeAdjustedSettings() {
        // Game mode: ADV settings type 5, 2 = game, 1 = normal
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xC0, 0x00, 0x04, 0x76,
                        0x02, 0x05, 0x02, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeGameMode(0x76, true));
        // Sleep mode: ADV settings type 10, 1 = on, 2 = off
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xC0, 0x00, 0x04, 0x79,
                        0x02, 0x0A, 0x01, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeSleepMode(0x79, true));
        // ADV notify subscription: type 0xC3, opcode 1
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xC3, 0x00, 0x02, 0x79,
                        0x01, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeAdvNotify(0x79, true));
    }

    @Test
    public void encodeAncModeUsesAdvAttribute11() {
        // ADV settings type 11 (ANC_VOICE): mode byte + seven zero parameters.
        // Captured from the official QCY app: mode 1 = ANC, 2 = off, 3 = transparency.
        final byte[] expected = new byte[]{
                (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xC0, 0x00, 0x0B, 0x78,
                0x09, 0x0B, 0x01,
                0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                (byte) 0xEF
        };
        Assert.assertArrayEquals(expected, QCYProtocol.INSTANCE.encodeAncMode(0x78, QCYAncMode.ANC));

        final byte[] off = QCYProtocol.INSTANCE.encodeAncMode(0x79, QCYAncMode.OFF);
        Assert.assertEquals(0x02, off[10]);
        final byte[] transparency = QCYProtocol.INSTANCE.encodeAncMode(0x7A, QCYAncMode.TRANSPARENCY);
        Assert.assertEquals(0x03, transparency[10]);
    }

    @Test
    public void encodeKeySettingsWritesFullTable() {
        final List<QCYProtocol.KeySetting> settings = Arrays.asList(
                new QCYProtocol.KeySetting(1, 1, 7),
                new QCYProtocol.KeySetting(2, 1, 6)
        );

        final byte[] expected = new byte[]{
                (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xC0, 0x00, 0x09, 0x78,
                0x07, 0x02,
                0x01, 0x01, 0x07,
                0x02, 0x01, 0x06,
                (byte) 0xEF
        };
        Assert.assertArrayEquals(expected, QCYProtocol.INSTANCE.encodeKeySettings(0x78, settings));

        final List<QCYProtocol.KeySetting> parsed = QCYProtocol.INSTANCE.parseKeySettings(
                new byte[]{0x01, 0x01, 0x07, 0x02, 0x01, 0x06});
        Assert.assertEquals(2, parsed.size());
        Assert.assertEquals(1, parsed.get(0).getKeyNum());
        Assert.assertEquals(7, parsed.get(0).getFunction());
    }

    @Test
    public void defaultKeySettingsKeepReservedRecords() {
        final List<QCYProtocol.KeySetting> defaults = QCYProtocol.INSTANCE.defaultKeySettings();
        // 10 configurable gestures + 5 reserved actions per side.
        Assert.assertEquals(20, defaults.size());
        Assert.assertTrue(defaults.contains(new QCYProtocol.KeySetting(1, 0x81, 0x80)));
        Assert.assertTrue(defaults.contains(new QCYProtocol.KeySetting(2, 0x85, 0x80)));
    }

    @Test
    public void encodeDefaultKeyTableFitsInOneWrite() {
        final byte[] frame = QCYProtocol.INSTANCE.encodeKeySettings(
                0x01, QCYProtocol.INSTANCE.defaultKeySettings());
        // FE DC BA | C0 C0 | len=0x3F (sn + TLV) | sn | 3D 02 + 60 data | EF
        Assert.assertEquals(71, frame.length);
        Assert.assertEquals(0x3F, frame[6] & 0xFF);
        Assert.assertEquals(0x3D, frame[8] & 0xFF);
        Assert.assertEquals(0x02, frame[9] & 0xFF);
    }

    @Test
    public void keyActionTreatsJieLiNoneAsNone() {
        // 0x7F was observed to act as "no function", like 0.
        Assert.assertEquals(QCYKeyAction.NONE, QCYKeyAction.Companion.fromCode(0x7F));
        Assert.assertEquals(QCYKeyAction.NONE, QCYKeyAction.Companion.fromCode(0x00));
        Assert.assertEquals(QCYKeyAction.GAME_MODE, QCYKeyAction.Companion.fromCode(0x07));
    }

    @Test
    public void keyActionAncCycleIsFunctionTen() {
        // Verified on the T13 ANC2: function 10 cycles the ANC modes;
        // 11/12/13 have no effect when assigned.
        Assert.assertEquals(QCYKeyAction.ANC_CYCLE, QCYKeyAction.Companion.fromCode(10));
        Assert.assertNull(QCYKeyAction.Companion.fromCode(11));
        Assert.assertNull(QCYKeyAction.Companion.fromCode(12));
        Assert.assertNull(QCYKeyAction.Companion.fromCode(13));
    }

    @Test
    public void defaultKeySettingsMatchFactoryLayout() {
        final List<QCYProtocol.KeySetting> defaults = QCYProtocol.INSTANCE.defaultKeySettings();
        // Factory defaults observed on the device: single = volume, double =
        // play/pause, triple = voice/next, quad = none, hold = game / ANC cycle.
        Assert.assertEquals(new QCYProtocol.KeySetting(1, 1, 5), defaults.get(0));
        Assert.assertEquals(new QCYProtocol.KeySetting(2, 1, 6), defaults.get(1));
        Assert.assertEquals(new QCYProtocol.KeySetting(1, 2, 1), defaults.get(2));
        Assert.assertEquals(new QCYProtocol.KeySetting(2, 2, 1), defaults.get(3));
        Assert.assertEquals(new QCYProtocol.KeySetting(1, 3, 4), defaults.get(4));
        Assert.assertEquals(new QCYProtocol.KeySetting(2, 3, 3), defaults.get(5));
        Assert.assertEquals(new QCYProtocol.KeySetting(1, 4, 0), defaults.get(6));
        Assert.assertEquals(new QCYProtocol.KeySetting(2, 4, 0), defaults.get(7));
        Assert.assertEquals(new QCYProtocol.KeySetting(1, 5, 7), defaults.get(8));
        Assert.assertEquals(new QCYProtocol.KeySetting(2, 5, 10), defaults.get(9));
    }

    @Test
    public void decodeAdvInfoSyncsSettings() {
        final byte[] attributes = concat(
                attr(5, 2), // game mode on
                attr(8, 1), // in-ear detection on
                attr(10, 1), // sleep mode on
                attr(1, "QCY T13 ANC2".getBytes()), // device name
                attr(11, 3, 0, 0, 0, 0, 0, 0, 0), // transparency
                attr(2, 1, 1, 7, 2, 2, 1, 1, 0x81, 0x80) // L single = game, R double = play/pause, reserved
        );
        final byte[] frame = advResponseFrame(0xC1, 0x70, attributes);
        final List<QCYProtocol.Frame> frames = new QCYProtocol.FrameDecoder().append(frame);
        Assert.assertEquals(1, frames.size());

        final List<GBDeviceEvent> events = QCYProtocol.INSTANCE.decodeResponse(frames.get(0));
        Assert.assertEquals(1, events.size());
        Assert.assertTrue(events.get(0) instanceof GBDeviceEventUpdatePreferences);

        final GBDeviceEventUpdatePreferences prefs = (GBDeviceEventUpdatePreferences) events.get(0);
        Assert.assertEquals(true, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_HEADPHONES_LOW_LATENCY));
        Assert.assertEquals(true, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_SLEEP_MODE));
        Assert.assertEquals("QCY T13 ANC2", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_DEVICE_NAME));
        Assert.assertEquals("transparency", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_ANC_MODE));
        Assert.assertEquals("game_mode", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_KEY_LEFT_SINGLE));
        Assert.assertEquals("play_pause", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_KEY_RIGHT_DOUBLE));
        Assert.assertFalse(prefs.preferences.containsKey(DeviceSettingsPreferenceConst.PREF_QCY_KEY_LEFT_QUADRUPLE));
    }

    @Test
    public void keySettingsFromFrameUsesPushPayload() {
        final byte[] attributes = attr(2, 1, 5, 11);
        final byte[] frame = advPushFrame(0xC2, 0x71, attributes);
        final List<QCYProtocol.Frame> frames = new QCYProtocol.FrameDecoder().append(frame);
        Assert.assertEquals(1, frames.size());

        final List<QCYProtocol.KeySetting> keys = QCYProtocol.INSTANCE.keySettingsFromFrame(frames.get(0));
        Assert.assertNotNull(keys);
        Assert.assertEquals(1, keys.size());
        Assert.assertEquals(1, keys.get(0).getKeyNum());
        Assert.assertEquals(5, keys.get(0).getAction());
        Assert.assertEquals(11, keys.get(0).getFunction());
    }

    @Test
    public void decodeRealDeviceSnapshot() {
        // Full 0xC1 response captured from the T13 ANC2 (snapA.txt).
        final byte[] attributes = hex(
                "0208023d0201010502010601020102020101030402030301040002040001050702050a018180028180" +
                "01828002828001838002838001848002848001858002858005094a4c3030020a02020501020c32" +
                "090b01060000400040000d015143592054313320414e43320507010101010400646400");
        final byte[] frame = advResponseFrame(0xC1, 0x76, attributes);
        final List<QCYProtocol.Frame> frames = new QCYProtocol.FrameDecoder().append(frame);
        Assert.assertEquals(1, frames.size());

        final List<GBDeviceEvent> events = QCYProtocol.INSTANCE.decodeResponse(frames.get(0));
        Assert.assertEquals(4, events.size());

        final GBDeviceEventBatteryInfo left = (GBDeviceEventBatteryInfo) events.get(0);
        final GBDeviceEventBatteryInfo right = (GBDeviceEventBatteryInfo) events.get(1);
        final GBDeviceEventBatteryInfo caseBattery = (GBDeviceEventBatteryInfo) events.get(2);
        Assert.assertEquals(100, left.level);
        Assert.assertEquals(100, right.level);
        Assert.assertEquals(GBDevice.BATTERY_UNKNOWN, caseBattery.level);
        Assert.assertEquals(BatteryState.UNKNOWN, caseBattery.state);

        final GBDeviceEventUpdatePreferences prefs = (GBDeviceEventUpdatePreferences) events.get(3);
        Assert.assertEquals(false, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_HEADPHONES_LOW_LATENCY));
        // Snapshot has ADV type 10 = 2 -> sleep mode disabled
        Assert.assertEquals(false, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_SLEEP_MODE));
        Assert.assertEquals("QCY T13 ANC2", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_DEVICE_NAME));
        Assert.assertEquals("anc", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_ANC_MODE));
        Assert.assertEquals("volume_up", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_KEY_LEFT_SINGLE));
        Assert.assertEquals("volume_down", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_KEY_RIGHT_SINGLE));
        Assert.assertEquals("play_pause", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_KEY_LEFT_DOUBLE));
        Assert.assertEquals("voice_assistant", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_KEY_LEFT_TRIPLE));
        Assert.assertEquals("next", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_KEY_RIGHT_TRIPLE));
        Assert.assertEquals("game_mode", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_KEY_LEFT_HOLD));
        Assert.assertEquals("anc_cycle", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_KEY_RIGHT_HOLD));
        Assert.assertEquals("none", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_KEY_LEFT_QUADRUPLE));
    }

    @Test
    public void decodeAdvBattery() {
        final List<QCYProtocol.Frame> frames = new QCYProtocol.FrameDecoder().append(ADV_BATTERY_FRAME);
        Assert.assertEquals(1, frames.size());

        final List<GBDeviceEvent> events = QCYProtocol.INSTANCE.decodeResponse(frames.get(0));
        Assert.assertEquals(3, events.size());

        final GBDeviceEventBatteryInfo left = (GBDeviceEventBatteryInfo) events.get(0);
        Assert.assertEquals(QCYProtocol.BATTERY_INDEX_LEFT, left.batteryIndex);
        Assert.assertEquals(5, left.level);
        Assert.assertEquals(BatteryState.BATTERY_CHARGING, left.state);

        final GBDeviceEventBatteryInfo right = (GBDeviceEventBatteryInfo) events.get(1);
        Assert.assertEquals(QCYProtocol.BATTERY_INDEX_RIGHT, right.batteryIndex);
        Assert.assertEquals(100, right.level);
        Assert.assertEquals(BatteryState.BATTERY_NORMAL, right.state);

        final GBDeviceEventBatteryInfo caseBattery = (GBDeviceEventBatteryInfo) events.get(2);
        Assert.assertEquals(QCYProtocol.BATTERY_INDEX_CASE, caseBattery.batteryIndex);
        Assert.assertEquals(66, caseBattery.level);
    }

    @Test
    public void decodePushedBatteryZeroCaseIsUnknown() {
        // Push frame: flag 0x80, payload [sn][TLV], no status byte
        final byte[] push = new byte[]{
                (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0x80, (byte) 0xC2, 0x00, 0x06, 0x7A,
                0x04, 0x00, 0x64, 0x64, 0x00, (byte) 0xEF
        };
        final List<QCYProtocol.Frame> frames = new QCYProtocol.FrameDecoder().append(push);
        Assert.assertEquals(1, frames.size());

        final List<GBDeviceEvent> events = QCYProtocol.INSTANCE.decodeResponse(frames.get(0));
        Assert.assertEquals(3, events.size());
        Assert.assertEquals(100, ((GBDeviceEventBatteryInfo) events.get(0)).level);
        Assert.assertEquals(100, ((GBDeviceEventBatteryInfo) events.get(1)).level);
        Assert.assertEquals(GBDevice.BATTERY_UNKNOWN, ((GBDeviceEventBatteryInfo) events.get(2)).level);
        Assert.assertEquals(BatteryState.UNKNOWN, ((GBDeviceEventBatteryInfo) events.get(2)).state);
    }

    @Test
    public void decodeTargetInfoVersion() {
        final byte[] project = "jl_sdk_ac697_publish".getBytes();
        Assert.assertEquals(20, project.length);

        final byte[] frame = new byte[7 + 2 + 4 + 2 + project.length + 1];
        int i = 0;
        frame[i++] = (byte) 0xFE;
        frame[i++] = (byte) 0xDC;
        frame[i++] = (byte) 0xBA;
        frame[i++] = 0x00;
        frame[i++] = 0x03;
        frame[i++] = 0x00;
        frame[i++] = (byte) 0x1C; // payload length = status+sn + 4 + 22
        frame[i++] = 0x00; // status
        frame[i++] = 0x74; // sn
        frame[i++] = 0x03;
        frame[i++] = 0x05;
        frame[i++] = 0x03;
        frame[i++] = 0x40;
        frame[i++] = 0x15;
        frame[i++] = 0x0C;
        System.arraycopy(project, 0, frame, i, project.length);
        i += project.length;
        frame[i] = (byte) 0xEF;

        final List<QCYProtocol.Frame> frames = new QCYProtocol.FrameDecoder().append(frame);
        Assert.assertEquals(1, frames.size());

        final List<GBDeviceEvent> events = QCYProtocol.INSTANCE.decodeResponse(frames.get(0));
        Assert.assertEquals(1, events.size());
        // Attribute 5 is nibble-coded: 03 40 -> 0.3.4.0, as shown by the official app.
        Assert.assertEquals("0.3.4.0", ((GBDeviceEventVersionInfo) events.get(0)).fwVersion);
    }

    @Test
    public void decodeTargetInfoFallsBackToProjectName() {
        final byte[] project = "jl_sdk_ac697_publish".getBytes();
        final int len = 2 + 2 + project.length;
        final byte[] frame = new byte[7 + len + 1];
        int i = 0;
        frame[i++] = (byte) 0xFE;
        frame[i++] = (byte) 0xDC;
        frame[i++] = (byte) 0xBA;
        frame[i++] = 0x00;
        frame[i++] = 0x03;
        frame[i++] = (byte) (len >> 8);
        frame[i++] = (byte) len;
        frame[i++] = 0x00; // status
        frame[i++] = 0x74; // sn
        frame[i++] = 0x15;
        frame[i++] = 0x0C;
        System.arraycopy(project, 0, frame, i, project.length);
        i += project.length;
        frame[i] = (byte) 0xEF;

        final List<QCYProtocol.Frame> frames = new QCYProtocol.FrameDecoder().append(frame);
        Assert.assertEquals(1, frames.size());

        final List<GBDeviceEvent> events = QCYProtocol.INSTANCE.decodeResponse(frames.get(0));
        Assert.assertEquals(1, events.size());
        Assert.assertEquals("jl_sdk_ac697_publish", ((GBDeviceEventVersionInfo) events.get(0)).fwVersion);
    }

    @Test
    public void encodeBalance() {
        // ADV settings type 12, 0..100 with 50 = center (write verified on the device)
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xC0, 0x00, 0x04, 0x7C,
                        0x02, 0x0C, 0x32, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeSetBalance(0x7C, 0));
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xC0, 0x00, 0x04, 0x7D,
                        0x02, 0x0C, 0x00, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeSetBalance(0x7D, -50));
        final byte[] right = QCYProtocol.INSTANCE.encodeSetBalance(0x7E, 50);
        Assert.assertEquals(0x64, right[10] & 0xFF);
        // Out-of-range values are clamped to the device range.
        final byte[] clamped = QCYProtocol.INSTANCE.encodeSetBalance(0x7F, 99);
        Assert.assertEquals(0x64, clamped[10] & 0xFF);
    }

    @Test
    public void decodeAdvInfoSyncsBalance() {
        final byte[] frame = advResponseFrame(0xC1, 0x70, attr(12, 0x2E)); // 46 -> -4
        final List<QCYProtocol.Frame> frames = new QCYProtocol.FrameDecoder().append(frame);
        Assert.assertEquals(1, frames.size());

        final List<GBDeviceEvent> events = QCYProtocol.INSTANCE.decodeResponse(frames.get(0));
        Assert.assertEquals(1, events.size());
        final GBDeviceEventUpdatePreferences prefs = (GBDeviceEventUpdatePreferences) events.get(0);
        Assert.assertEquals(-4, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_BALANCE));

        final byte[] centered = advResponseFrame(0xC1, 0x71, attr(12, 50));
        final List<GBDeviceEvent> centeredEvents = QCYProtocol.INSTANCE.decodeResponse(
                new QCYProtocol.FrameDecoder().append(centered).get(0));
        Assert.assertEquals(0, ((GBDeviceEventUpdatePreferences) centeredEvents.get(0)).preferences
                .get(DeviceSettingsPreferenceConst.PREF_QCY_BALANCE));
    }

    @Test
    public void statePollMaskCoversBalanceAndDeviceName() {
        Assert.assertEquals(0x1D23, QCYProtocol.ADV_STATE_POLL_MASK);
    }

    @Test
    public void encodeEqRead() {
        // Vendor command FE 01 20 inside the RCSP custom tunnel (cmd 0xFF)
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xFF, 0x00, 0x04, (byte) 0x80,
                        (byte) 0xFE, 0x01, 0x20, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeGetEq(0x80));
    }

    @Test
    public void encodeEqWrite() {
        // A single +5 dB boost on the 60 Hz band: flat bands are skipped and the
        // master gain counteracts the boost, as in the official app.
        final byte[] frame = QCYProtocol.INSTANCE.encodeSetEqFromGains(
                0x81, Arrays.asList(0, 5, 0, 0, 0, 0, 0, 0, 0, 0));
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xFF, 0x00, 0x0C, (byte) 0x81,
                        0x20, 0x09, (byte) 0x80, // cmd, len, saveIndex
                        0x0C, (byte) 0xFE, // masterGain -500 (-5.0 dB)
                        0x3C, 0x00, // 60 Hz
                        (byte) 0xF4, 0x01, // +5.00 dB
                        0x1E, 0x00, // Q 0.30
                        (byte) 0xEF
                },
                frame);
    }

    @Test
    public void eqRoundTripKeepsGains() {
        final List<Integer> gains = Arrays.asList(-3, 0, 4, -12, 12, 1, 0, -1, 2, 0);
        final byte[] frame = QCYProtocol.INSTANCE.encodeSetEqFromGains(0x82, gains);
        // Wrap the written profile in a response frame the way the device echoes it.
        final byte[] echo = responseFrame(0xFF, 0x82, java.util.Arrays.copyOfRange(frame, 8, frame.length - 1));
        final List<QCYProtocol.Frame> frames = new QCYProtocol.FrameDecoder().append(echo);
        Assert.assertEquals(1, frames.size());

        final QCYProtocol.EqState state = QCYProtocol.INSTANCE.eqStateFromFrame(frames.get(0));
        Assert.assertNotNull(state);
        Assert.assertEquals(QCYProtocol.EQ_SAVE_INDEX_CUSTOM, state.getSaveIndex());
        Assert.assertEquals(-1200, state.getMasterGainHundredths());
        Assert.assertEquals(7, state.getBands().size());
        Assert.assertEquals(4, state.gainFor(200));
        Assert.assertEquals(-12, state.gainFor(300));
        Assert.assertEquals(12, state.gainFor(500));

        final List<GBDeviceEvent> events = QCYProtocol.INSTANCE.decodeResponse(frames.get(0));
        Assert.assertEquals(1, events.size());
        final GBDeviceEventUpdatePreferences prefs = (GBDeviceEventUpdatePreferences) events.get(0);
        Assert.assertEquals(-3, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_0));
        Assert.assertEquals(4, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_2));
        Assert.assertEquals(0, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_1));
        Assert.assertEquals("custom", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_PRESET));
        Assert.assertEquals(-1200,
                prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_MASTER_GAIN));
    }

    @Test
    public void decodeEqFromLiveCapture() {
        // Read response captured from the T13 ANC2: preset slot 3, master gain
        // -4.8 dB, four non-flat bands (60, 200, 300, 500 Hz).
        final byte[] echo = responseFrame(0xFF, 0x90, hex(
                "201b0320fe3c00f4011e00c8003efe96002c0138ff9600f4016aff9600"));
        final List<QCYProtocol.Frame> frames = new QCYProtocol.FrameDecoder().append(echo);
        Assert.assertEquals(1, frames.size());

        final QCYProtocol.EqState state = QCYProtocol.INSTANCE.eqStateFromFrame(frames.get(0));
        Assert.assertNotNull(state);
        Assert.assertEquals(3, state.getSaveIndex());
        Assert.assertEquals(-480, state.getMasterGainHundredths());
        Assert.assertEquals(4, state.getBands().size());
        Assert.assertEquals(60, state.getBands().get(0).getFrequency());
        Assert.assertEquals(5, state.getBands().get(0).getGain());
        Assert.assertEquals(30, state.getBands().get(0).getQHundredths());
        // -4.5 dB rounds to -4, -1.5 dB to -1
        Assert.assertEquals(-4, state.getBands().get(1).getGain());
        Assert.assertEquals(150, state.getBands().get(1).getQHundredths());
        Assert.assertEquals(-2, state.getBands().get(2).getGain());
        Assert.assertEquals(-1, state.getBands().get(3).getGain());
        Assert.assertEquals(0, state.gainFor(30));
        Assert.assertEquals(5, state.gainFor(60));

        final List<GBDeviceEvent> events = QCYProtocol.INSTANCE.decodeResponse(frames.get(0));
        final GBDeviceEventUpdatePreferences prefs = (GBDeviceEventUpdatePreferences) events.get(0);
        Assert.assertEquals(5, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_1));
        Assert.assertEquals(-4, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_2));
        Assert.assertEquals(-2, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_3));
        Assert.assertEquals(-1, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_4));
    }

    @Test
    public void decodeFactoryEqPreset() {
        // Live read from the T13 ANC2 after a reset: slot 1, master gain
        // -4.77 dB, and the device's own Q values (1.0 / 1.5 / 1.2 / 0.7).
        final byte[] echo = responseFrame(0xFF, 0xB0, hex(
                "203f0123fe1e006aff64003c0064006400c800dafd96002c0106ff9600f4016aff9600" +
                "080764007800280a72014600e02efa0046006419960046005f5400004600"));
        final List<QCYProtocol.Frame> frames = new QCYProtocol.FrameDecoder().append(echo);
        Assert.assertEquals(1, frames.size());

        final QCYProtocol.EqState state = QCYProtocol.INSTANCE.eqStateFromFrame(frames.get(0));
        Assert.assertNotNull(state);
        Assert.assertEquals(QCYProtocol.EQ_SAVE_INDEX_FACTORY, state.getSaveIndex());
        Assert.assertEquals(-477, state.getMasterGainHundredths());
        Assert.assertEquals(10, state.getBands().size());
        Assert.assertEquals(-150, state.getBands().get(0).getGainHundredths());
        Assert.assertEquals(100, state.getBands().get(0).getQHundredths());
        Assert.assertEquals(370, state.getBands().get(6).getGainHundredths());
        Assert.assertEquals(70, state.getBands().get(6).getQHundredths());

        Assert.assertEquals(
                QCYEqPreset.FACTORY,
                QCYEqPreset.Companion.forGains(state.toCurve().gains()));

        final List<GBDeviceEvent> events = QCYProtocol.INSTANCE.decodeResponse(frames.get(0));
        final GBDeviceEventUpdatePreferences prefs = (GBDeviceEventUpdatePreferences) events.get(0);
        Assert.assertEquals("factory", prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_PRESET));
        Assert.assertEquals(-1, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_0));
        Assert.assertEquals(1, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_1));
        Assert.assertEquals(-5, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_2));
        Assert.assertEquals(4, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_EQ_BAND_6));
    }

    @Test
    public void encodeFactoryPresetKeepsExactCurveAndMasterGain() {
        final byte[] frame = QCYProtocol.INSTANCE.encodeSetEqCurve(
                0x91, QCYProtocol.EQ_SAVE_INDEX_FACTORY, QCYEqPreset.FACTORY.getCurve());
        // cmd, len, saveIndex, master gain -477, then only non-flat bands
        Assert.assertEquals(0x20, frame[8] & 0xFF);
        Assert.assertEquals(0x01, frame[10] & 0xFF);
        Assert.assertEquals(0x23, frame[11] & 0xFF); // 0xFE23 = -477, little-endian
        Assert.assertEquals(0xFE, frame[12] & 0xFF);
        // 30 Hz, -1.50 dB, Q 1.00
        Assert.assertEquals(0x1E, frame[13] & 0xFF);
        Assert.assertEquals(0x00, frame[14] & 0xFF);
        Assert.assertEquals(0x6A, frame[15] & 0xFF);
        Assert.assertEquals(0xFF, frame[16] & 0xFF);
        Assert.assertEquals(0x64, frame[17] & 0xFF);
        Assert.assertEquals(0x00, frame[18] & 0xFF);
        // 60 Hz, +1.00 dB, Q 1.00
        Assert.assertEquals(0x3C, frame[19] & 0xFF);
        Assert.assertEquals(0x00, frame[20] & 0xFF);
        Assert.assertEquals(0x64, frame[21] & 0xFF);
        Assert.assertEquals(0x00, frame[22] & 0xFF);
        Assert.assertEquals(0x64, frame[23] & 0xFF);
        Assert.assertEquals(0x00, frame[24] & 0xFF);
    }

    @Test
    public void encodeSavedPresetUsesItsSaveIndex() {
        final byte[] frame = QCYProtocol.INSTANCE.encodeSetEqFromGains(
                0x92, Arrays.asList(0, 5, 0, 0, 0, 0, 0, 0, 0, 0), 137);
        Assert.assertEquals(137, frame[10] & 0xFF);
        Assert.assertEquals(0x0C, frame[11] & 0xFF);
        Assert.assertEquals(0xFE, frame[12] & 0xFF);
    }

    @Test
    public void eqPresetMatching() {
        final List<Integer> zeros = Arrays.asList(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        Assert.assertEquals(QCYEqPreset.DEFAULT, QCYEqPreset.Companion.forGains(zeros));
        Assert.assertEquals(QCYEqPreset.CUSTOM, QCYEqPreset.Companion.forGains(
                Arrays.asList(1, 0, 0, 0, 0, 0, 0, 0, 0, 0)));
    }

    @Test
    public void encodePowerOffTimer() {
        // 15 minutes: [14][04][0F 00][00 00] inside the custom tunnel
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xFF, 0x00, 0x07, (byte) 0x83,
                        0x14, 0x04, 0x0F, 0x00, 0x00, 0x00, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeSetPowerOffTimer(0x83, 15));
        // Disabled: 0xFFFF
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xFF, 0x00, 0x07, (byte) 0x84,
                        0x14, 0x04, (byte) 0xFF, (byte) 0xFF, 0x00, 0x00, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeDisablePowerOffTimer(0x84));
        // Read: FE 01 14
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xFF, 0x00, 0x04, (byte) 0x85,
                        (byte) 0xFE, 0x01, 0x14, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeGetPowerOffTimer(0x85));
    }

    @Test
    public void decodePowerOffTimer() {
        final byte[] frame = responseFrame(0xFF, 0x86, hex("14040f000000"));
        final List<GBDeviceEvent> events = QCYProtocol.INSTANCE.decodeResponse(
                new QCYProtocol.FrameDecoder().append(frame).get(0));
        Assert.assertEquals(1, events.size());
        final GBDeviceEventUpdatePreferences prefs = (GBDeviceEventUpdatePreferences) events.get(0);
        Assert.assertEquals(15, prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_POWER_OFF_TIMER));

        final byte[] disabled = responseFrame(0xFF, 0x87, hex("1404ffff0000"));
        final List<GBDeviceEvent> disabledEvents = QCYProtocol.INSTANCE.decodeResponse(
                new QCYProtocol.FrameDecoder().append(disabled).get(0));
        Assert.assertEquals(0, ((GBDeviceEventUpdatePreferences) disabledEvents.get(0)).preferences
                .get(DeviceSettingsPreferenceConst.PREF_QCY_POWER_OFF_TIMER));
    }

    @Test
    public void encodeAndDecodeDisconnectPowerOff() {
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xFF, 0x00, 0x05, (byte) 0x88,
                        0x1F, 0x02, 0x05, 0x00, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeSetDisconnectPowerOff(0x88, 5));
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xFF, 0x00, 0x04, (byte) 0x89,
                        (byte) 0xFE, 0x01, 0x1F, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeGetDisconnectPowerOff(0x89));

        final byte[] frame = responseFrame(0xFF, 0x8A, hex("1f020500"));
        final List<GBDeviceEvent> events = QCYProtocol.INSTANCE.decodeResponse(
                new QCYProtocol.FrameDecoder().append(frame).get(0));
        Assert.assertEquals(1, events.size());
        final GBDeviceEventUpdatePreferences prefs = (GBDeviceEventUpdatePreferences) events.get(0);
        Assert.assertEquals("min_5",
                prefs.preferences.get(DeviceSettingsPreferenceConst.PREF_QCY_DISCONNECT_POWER_OFF));
        Assert.assertEquals(5, QCYDisconnectPowerOff.Companion.fromMinutes(5).getMinutes());
    }

    @Test
    public void encodeDeviceRename() {
        // ADV type 1, captured from the official app for "QCY T13 ANC2"
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xC0, 0x00, 0x0F, (byte) 0x82,
                        0x0D, 0x01, 0x51, 0x43, 0x59, 0x20, 0x54, 0x31, 0x33, 0x20, 0x41, 0x4E, 0x43, 0x32,
                        (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeSetDeviceName(0x82, "QCY T13 ANC2"));
    }

    @Test
    public void encodeAdvSysOps() {
        Assert.assertArrayEquals(
                new byte[]{
                        (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, (byte) 0xC0, (byte) 0xC5, 0x00, 0x02, (byte) 0x8B,
                        0x01, (byte) 0xEF
                },
                QCYProtocol.INSTANCE.encodeAdvSysOp(0x8B, QCYProtocol.ADV_SYS_OP_RESTORE));
        final byte[] clearPair = QCYProtocol.INSTANCE.encodeAdvSysOp(
                0x8C, QCYProtocol.ADV_SYS_OP_CLEAR_PAIR);
        Assert.assertEquals(0x02, clearPair[8] & 0xFF);
    }

    @Test
    public void decoderReassemblesSplitAndPipelinedFrames() {
        final QCYProtocol.FrameDecoder decoder = new QCYProtocol.FrameDecoder();

        // Split in the middle of the magic/frame
        Assert.assertTrue(decoder.append(new byte[]{(byte) 0xFE, (byte) 0xDC}).isEmpty());
        final List<QCYProtocol.Frame> frames = decoder.append(
                java.util.Arrays.copyOfRange(ADV_BATTERY_FRAME, 2, ADV_BATTERY_FRAME.length));
        Assert.assertEquals(1, frames.size());
        Assert.assertEquals(0xC1, frames.get(0).getCmd());

        // Two frames in one notification, with leading noise
        final byte[] twoFrames = new byte[ADV_BATTERY_FRAME.length * 2 + 3];
        twoFrames[0] = 0x01;
        twoFrames[1] = 0x02;
        twoFrames[2] = 0x03;
        System.arraycopy(ADV_BATTERY_FRAME, 0, twoFrames, 3, ADV_BATTERY_FRAME.length);
        System.arraycopy(ADV_BATTERY_FRAME, 0, twoFrames, 3 + ADV_BATTERY_FRAME.length, ADV_BATTERY_FRAME.length);

        final List<QCYProtocol.Frame> pipelined = decoder.append(twoFrames);
        Assert.assertEquals(2, pipelined.size());
    }

    @Test
    public void decodeIgnoresErrorsAndGarbage() {
        final QCYProtocol.FrameDecoder decoder = new QCYProtocol.FrameDecoder();
        // Unsupported command: status 0x02, no data
        final byte[] error = new byte[]{
                (byte) 0xFE, (byte) 0xDC, (byte) 0xBA, 0x00, (byte) 0xC1, 0x00, 0x02, 0x02, 0x74, (byte) 0xEF
        };
        final List<QCYProtocol.Frame> frames = decoder.append(error);
        Assert.assertEquals(1, frames.size());
        Assert.assertTrue(QCYProtocol.INSTANCE.decodeResponse(frames.get(0)).isEmpty());

        // Unframed bytes, then a valid frame: must resynchronise
        Assert.assertTrue(decoder.append(new byte[]{0x01, 0x02, 0x03, 0x04}).isEmpty());
        Assert.assertEquals(1, decoder.append(ADV_BATTERY_FRAME).size());

        // Truncated frame (length announces more data than present)
        Assert.assertTrue(decoder.append(java.util.Arrays.copyOf(ADV_BATTERY_FRAME, 10)).isEmpty());
        Assert.assertEquals(1, decoder.append(
                java.util.Arrays.copyOfRange(ADV_BATTERY_FRAME, 10, ADV_BATTERY_FRAME.length)).size());
    }

    private static byte[] hex(String hex) {
        final byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static byte[] attr(int type, int... data) {
        final byte[] out = new byte[data.length + 2];
        out[0] = (byte) (data.length + 1);
        out[1] = (byte) type;
        for (int i = 0; i < data.length; i++) {
            out[i + 2] = (byte) data[i];
        }
        return out;
    }

    private static byte[] attr(int type, byte[] data) {
        final byte[] out = new byte[data.length + 2];
        out[0] = (byte) (data.length + 1);
        out[1] = (byte) type;
        System.arraycopy(data, 0, out, 2, data.length);
        return out;
    }

    private static byte[] concat(byte[]... arrays) {
        int length = 0;
        for (byte[] array : arrays) {
            length += array.length;
        }
        final byte[] out = new byte[length];
        int offset = 0;
        for (byte[] array : arrays) {
            System.arraycopy(array, 0, out, offset, array.length);
            offset += array.length;
        }
        return out;
    }

    private static byte[] advResponseFrame(int cmd, int sn, byte[] attributes) {
        final int len = 2 + attributes.length;
        final byte[] frame = new byte[7 + len + 1];
        int i = 0;
        frame[i++] = (byte) 0xFE;
        frame[i++] = (byte) 0xDC;
        frame[i++] = (byte) 0xBA;
        frame[i++] = 0x00;
        frame[i++] = (byte) cmd;
        frame[i++] = (byte) (len >> 8);
        frame[i++] = (byte) len;
        frame[i++] = 0x00; // status
        frame[i++] = (byte) sn;
        System.arraycopy(attributes, 0, frame, i, attributes.length);
        i += attributes.length;
        frame[i] = (byte) 0xEF;
        return frame;
    }

    /** A generic `flags = 0` response frame carrying [data] after status and sn. */
    private static byte[] responseFrame(int cmd, int sn, byte[] data) {
        return advResponseFrame(cmd, sn, data);
    }

    private static byte[] advPushFrame(int cmd, int sn, byte[] attributes) {
        final int len = 1 + attributes.length;
        final byte[] frame = new byte[7 + len + 1];
        int i = 0;
        frame[i++] = (byte) 0xFE;
        frame[i++] = (byte) 0xDC;
        frame[i++] = (byte) 0xBA;
        frame[i++] = (byte) 0x80;
        frame[i++] = (byte) cmd;
        frame[i++] = (byte) (len >> 8);
        frame[i++] = (byte) len;
        frame[i++] = (byte) sn;
        System.arraycopy(attributes, 0, frame, i, attributes.length);
        i += attributes.length;
        frame[i] = (byte) 0xEF;
        return frame;
    }
}
