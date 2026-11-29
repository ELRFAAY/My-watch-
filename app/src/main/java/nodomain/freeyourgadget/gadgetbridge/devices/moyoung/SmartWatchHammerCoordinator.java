/*  Copyright (C) 2026 ELRFAAY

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
package nodomain.freeyourgadget.gadgetbridge.devices.moyoung;

import androidx.annotation.DrawableRes;

import java.util.regex.Pattern;

import nodomain.freeyourgadget.gadgetbridge.R;

/**
 * Smart Watch Hammer - a Moyoung / Da Fit watch (firmware MOY-9542-2.0.8).
 *
 * Advertised BLE name: "Smart Watch Hammer".
 *
 * Only the MTU is declared for now. It was previously paired using the
 * Colmi V89 profile, which uses MTU 508. Further capabilities (alarm slots,
 * REM sleep, stress, world clocks...) must be confirmed on the device
 * before being enabled here.
 */
public class SmartWatchHammerCoordinator extends AbstractMoyoungDeviceCoordinator {
    @Override
    protected Pattern getSupportedDeviceName() {
        return Pattern.compile("^Smart Watch Hammer$");
    }

    @Override
    public int getDeviceNameResource() {
        return R.string.devicetype_smart_watch_hammer;
    }

    @Override
    @DrawableRes
    public int getDefaultIconResource() {
        return R.drawable.ic_device_miwatch;
    }

    @Override
    public String getManufacturer() {
        return "Mo Young / Da Fit";
    }

    @Override
    public int getMtu() {
        return 508;
    }
}
