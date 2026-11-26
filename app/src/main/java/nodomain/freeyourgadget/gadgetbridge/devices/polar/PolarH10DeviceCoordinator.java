package nodomain.freeyourgadget.gadgetbridge.devices.polar;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSpecificSettings;
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst;
import nodomain.freeyourgadget.gadgetbridge.devices.EcgDataProvider;
import nodomain.freeyourgadget.gadgetbridge.devices.cards.QuickControl;
import nodomain.freeyourgadget.gadgetbridge.devices.cards.QuickControlSwitch;
import nodomain.freeyourgadget.gadgetbridge.entities.DaoSession;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;

public class PolarH10DeviceCoordinator extends AbstractPolarDeviceCoordinator {
    @Override
    public int getDeviceNameResource() {
        return R.string.devicetype_polarh10;
    }

    @Override
    protected Pattern getSupportedDeviceName() {
        return Pattern.compile("^Polar H10.*");
    }

    @Override
    public boolean supportsRealtimeData(@NonNull final GBDevice device) {
        return true;
    }

    /// ECG is streamed over the Polar Measurement Data service and recorded on the phone. The
    /// H9 shares {@link nodomain.freeyourgadget.gadgetbridge.service.devices.polar.PolarH10DeviceSupport}
    /// but has no PMD service, so the support class gates all PMD code on this.
    @Override
    public boolean supportsEcgMeasurement(@NonNull final GBDevice device) {
        return true;
    }

    @Nullable
    @Override
    public EcgDataProvider getEcgDataProvider(@NonNull final GBDevice device, @NonNull final DaoSession session) {
        return new PolarEcgDataProvider(device, session);
    }

    /// The "Record ECG" switch from the device settings, on the device card.
    @Override
    public List<QuickControl> getQuickControls(@NonNull final GBDevice device) {
        return Collections.singletonList(QuickControlSwitch.forPreference(
                DeviceSettingsPreferenceConst.PREF_POLAR_ECG_RECORDING,
                R.drawable.ic_ecg,
                R.string.polar_ecg_recording_title,
                false,
                d -> true,
                false
        ));
    }

    @Override
    public DeviceSpecificSettings getDeviceSpecificSettings(final GBDevice device) {
        final DeviceSpecificSettings deviceSpecificSettings = new DeviceSpecificSettings();
        deviceSpecificSettings.addRootScreen(R.xml.devicesettings_polar);
        return deviceSpecificSettings;
    }
}
