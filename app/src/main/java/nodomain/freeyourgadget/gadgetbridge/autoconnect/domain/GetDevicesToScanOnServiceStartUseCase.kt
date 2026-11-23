package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import kotlinx.coroutines.flow.first
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.SightingRepository
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import javax.inject.Inject

/**
 * Whether the starting service reconnects devices by scanning for them, and which: the disconnected Bluetooth LE
 * devices with auto-reconnect on.
 *
 * The beacon sightings are forgotten, so they last only as long as the service.
 */
class GetDevicesToScanOnServiceStartUseCase @Inject constructor(
    private val connectionSettings: ConnectionSettingsRepository,
    private val deviceManager: DeviceManager,
    private val sightings: SightingRepository,
) {
    suspend operator fun invoke(): ScanOnServiceStart {
        sightings.clear()
        if (!connectionSettings.settings.first().reconnectByScan) {
            return ScanOnServiceStart(reconnectByScan = false, devices = emptyList())
        }
        val devices = deviceManager.devices.filter { device ->
            device.deviceCoordinator.connectionType.usesBluetoothLE() &&
                device.state == GBDevice.State.NOT_CONNECTED &&
                connectionSettings.getAutoReconnect(device.address).first()
        }
        return ScanOnServiceStart(reconnectByScan = true, devices = devices)
    }
}
