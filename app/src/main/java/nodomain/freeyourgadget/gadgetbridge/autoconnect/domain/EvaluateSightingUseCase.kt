package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import kotlinx.coroutines.flow.first
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.SightingRepository
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import org.slf4j.LoggerFactory
import java.time.Clock
import javax.inject.Inject

/**
 * Decides what a scan seeing a device leads to. A device Gadgetbridge can connect to is connected. A beacon, which
 * it can only see, is marked as seen when its signal is strong enough and it went unseen for long enough.
 */
class EvaluateSightingUseCase @Inject constructor(
    private val deviceManager: DeviceManager,
    private val connectionSettings: ConnectionSettingsRepository,
    private val sightings: SightingRepository,
    private val clock: Clock,
) {
    /**
     * @param address the address the scan reported
     * @param rssi the signal strength of the sighting, in dBm
     */
    suspend operator fun invoke(address: String, rssi: Int): SightingDecision {
        val device = deviceManager.getDeviceByAddress(address)
        if (device == null) {
            LOG.error("onReceive: device not found")
            return SightingDecision.Ignore
        }
        if (device.deviceCoordinator.isConnectable) {
            return SightingDecision.Connect(device)
        }

        val settings = connectionSettings.getDeviceSettings(device.address).first()
        if (rssi < settings.scannableRssiThreshold) {
            LOG.debug("ignoring {} since RSSI is too low ({} < {})", address, rssi, settings.scannableRssiThreshold)
            return SightingDecision.Ignore
        }

        val now = clock.millis()
        val lastSighting = sightings.getLastSighting(address)
        sightings.setLastSighting(address, now)
        if (lastSighting != null) {
            val secondsSince = (now - lastSighting) / 1000
            if (secondsSince < settings.scannableUnseenSeconds) {
                LOG.debug(
                    "ignoring {}, since only {} seconds passed (< {})",
                    address,
                    secondsSince,
                    settings.scannableUnseenSeconds,
                )
                return SightingDecision.Ignore
            }
        }
        return SightingDecision.MarkAsSeen(device, forMillis = settings.scannableDebounceSeconds * 1000)
    }

    private companion object {
        val LOG = LoggerFactory.getLogger(EvaluateSightingUseCase::class.java)
    }
}
