/*  Copyright (C) 2026 Gadgetbridge contributors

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
package nodomain.freeyourgadget.gadgetbridge.devices.gloryfitpro

import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSpecificSettings
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSpecificSettingsScreen
import nodomain.freeyourgadget.gadgetbridge.devices.AbstractBLEDeviceCoordinator
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceCoordinator
import nodomain.freeyourgadget.gadgetbridge.devices.GenericSpo2SampleProvider
import nodomain.freeyourgadget.gadgetbridge.devices.SampleProvider
import nodomain.freeyourgadget.gadgetbridge.devices.SleepSessionProvider
import nodomain.freeyourgadget.gadgetbridge.devices.TimeSampleProvider
import nodomain.freeyourgadget.gadgetbridge.devices.gloryfit.GloryFitSleepSessionProvider
import nodomain.freeyourgadget.gadgetbridge.model.Spo2Sample
import nodomain.freeyourgadget.gadgetbridge.devices.gloryfit.GloryFitActivitySampleProvider
import nodomain.freeyourgadget.gadgetbridge.entities.AbstractActivitySample
import nodomain.freeyourgadget.gadgetbridge.entities.DaoSession
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.service.DeviceSupport
import nodomain.freeyourgadget.gadgetbridge.service.devices.gloryfitpro.GloryFitProSupport

/**
 * Base coordinator for watches speaking the "GloryFit Pro" BLE dialect (com.yc.gloryfitpro).
 * Concrete per-model coordinators (e.g. [nodomain.freeyourgadget.gadgetbridge.devices.gloryfitpro.watches.DM58Coordinator])
 * only supply the advertised-name pattern, manufacturer and display name.
 */
abstract class GloryFitProCoordinator : AbstractBLEDeviceCoordinator() {
    override fun getDefaultIconResource(): Int {
        return R.drawable.ic_device_amazfit_bip
    }

    override fun getDeviceKind(device: GBDevice): DeviceCoordinator.DeviceKind {
        return DeviceCoordinator.DeviceKind.WATCH
    }

    override fun createDeviceSupport(device: GBDevice): DeviceSupport {
        return GloryFitProSupport()
    }

    override fun suggestUnbindBeforePair(): Boolean {
        return false
    }

    /**
     * Identifier sent in the connect handshake (`01 e7 ab 01 <len> <id>`, then `01 e7 ab 02 01 01`), or null
     * to not send it. Watches that require it drop the connection ~30 s after connecting without it. A watch
     * that remembers a different id (e.g. from its vendor app) resets itself once when it receives this one,
     * so a non-null id should come with a pairing warning ([GloryFitProPairingWarningActivity]).
     */
    open fun getPairingId(): String? = null

    override fun supportsActivityTracking(device: GBDevice): Boolean {
        return true
    }

    override fun supportsHeartRateMeasurement(device: GBDevice): Boolean {
        return true
    }

    override fun supportsSpo2(device: GBDevice): Boolean {
        return true
    }

    override fun supportsActiveCalories(device: GBDevice): Boolean {
        return true
    }

    override fun supportsRemSleep(device: GBDevice): Boolean {
        return true
    }

    override fun supportsAwakeSleep(device: GBDevice): Boolean {
        return true
    }

    override fun getSleepSessionProvider(device: GBDevice, session: DaoSession): SleepSessionProvider {
        return GloryFitSleepSessionProvider(device, session)
    }

    override fun getSpo2SampleProvider(device: GBDevice, session: DaoSession): TimeSampleProvider<out Spo2Sample>? {
        return GenericSpo2SampleProvider(device, session)
    }

    override fun supportsMusicInfo(device: GBDevice): Boolean {
        // Not music info as such, but the watch can control media playback.
        return true
    }

    override fun supportsFindDevice(device: GBDevice): Boolean {
        return true
    }

    override fun getContactsSlotCount(device: GBDevice): Int {
        return 20
    }

    override fun getAlarmSlotCount(device: GBDevice): Int {
        return 5
    }

    override fun supportsWeather(device: GBDevice): Boolean {
        return true
    }

    override fun supportsAppNotifications(device: GBDevice): Boolean = true

    override fun supportsDataFetching(device: GBDevice): Boolean {
        return true
    }

    override fun getSampleProvider(
        device: GBDevice,
        session: DaoSession
    ): SampleProvider<out AbstractActivitySample>? {
        return GloryFitActivitySampleProvider(device, session)
    }

    override fun getDeviceSpecificSettings(device: GBDevice): DeviceSpecificSettings {
        val settings = DeviceSpecificSettings()
        val notifications = settings.addRootScreen(DeviceSpecificSettingsScreen.CALLS_AND_NOTIFICATIONS)
        notifications.add(R.xml.devicesettings_header_notifications)
        notifications.add(R.xml.devicesettings_send_app_notifications)
        notifications.add(R.xml.devicesettings_per_app_notifications)
        if (getContactsSlotCount(device) > 0) {
            notifications.add(R.xml.devicesettings_contacts)
        }
        return settings
    }
}
