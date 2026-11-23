package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import kotlinx.coroutines.flow.first
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import org.slf4j.LoggerFactory
import java.time.Clock
import java.util.Date
import javax.inject.Inject

/**
 * The devices to reconnect when the system restarts the service after its process ended: the last devices
 * Gadgetbridge tried to connect to, when auto-connect is on.
 *
 * It doesn't reconnect after a crash, nor within ten minutes of the last time it did, so that a device that crashes
 * the app doesn't keep it in a crash and restart loop. Deciding to reconnect records the time.
 */
class GetDevicesToReconnectAfterRestartUseCase @Inject constructor(
    private val connectionSettings: ConnectionSettingsRepository,
    private val deviceManager: DeviceManager,
    private val clock: Clock,
) {
    /**
     * @param previousProcessFailed whether the previous process crashed or stopped responding
     * @param isHandled whether the service already handles the device, which then isn't reconnected
     */
    suspend operator fun invoke(previousProcessFailed: Boolean, isHandled: (GBDevice) -> Boolean): List<GBDevice> {
        if (previousProcessFailed) {
            LOG.warn("Not reconnecting after restart, the previous process crashed")
            return emptyList()
        }
        val settings = connectionSettings.settings.first()
        if (!settings.autoConnectOnBluetooth) {
            LOG.info("Not reconnecting after restart, auto-connect is disabled")
            return emptyList()
        }
        val now = clock.millis()
        val lastReconnect = settings.lastRestartReconnectMillis
        if (lastReconnect <= now && now - lastReconnect < RESTART_RECONNECT_MIN_INTERVAL_MS) {
            LOG.warn("Not reconnecting after restart, the last restart reconnect was at {}", Date(lastReconnect))
            return emptyList()
        }
        connectionSettings.setLastRestartReconnect(now)

        return deviceManager.devices.filter { device ->
            if (device.address !in settings.lastDeviceAddresses) {
                return@filter false
            }
            if (!connectionSettings.getAutoReconnect(device.address).first()) {
                LOG.debug("Not reconnecting to {} after restart, auto-reconnect is disabled", device)
                return@filter false
            }
            if (isHandled(device)) {
                return@filter false
            }
            LOG.info("Reconnecting to {} after restart", device)
            true
        }
    }

    private companion object {
        val LOG = LoggerFactory.getLogger(GetDevicesToReconnectAfterRestartUseCase::class.java)
        const val RESTART_RECONNECT_MIN_INTERVAL_MS = 10 * 60 * 1000L
    }
}
