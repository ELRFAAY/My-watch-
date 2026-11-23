package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import kotlinx.coroutines.flow.first
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import org.slf4j.LoggerFactory
import javax.inject.Inject

/**
 * The devices to connect when a connect names no device: those with auto-reconnect on, among the last devices
 * Gadgetbridge tried to connect to, or among all of them when it doesn't reconnect only to those.
 */
class GetDevicesToConnectUseCase @Inject constructor(
    private val connectionSettings: ConnectionSettingsRepository,
    private val deviceManager: DeviceManager,
) {
    suspend operator fun invoke(): List<GBDevice> {
        val devices = deviceManager.devices
        if (devices.isEmpty()) {
            return emptyList()
        }
        val settings = connectionSettings.settings.first()
        val candidates = if (settings.reconnectOnlyToConnected) {
            // TODO volatile address
            devices.filter { it.address in settings.lastDeviceAddresses }
        } else {
            devices
        }
        return candidates.filter { device ->
            connectionSettings.getAutoReconnect(device.address).first().also { autoReconnect ->
                if (!autoReconnect) {
                    LOG.debug("connectToDevice - {} neither from extra nor auto reconnect (1)", device.address)
                }
            }
        }
    }

    private companion object {
        val LOG = LoggerFactory.getLogger(GetDevicesToConnectUseCase::class.java)
    }
}
