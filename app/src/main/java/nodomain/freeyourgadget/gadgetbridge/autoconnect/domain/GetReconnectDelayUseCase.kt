package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ReconnectBackoff
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ReconnectBackoffRepository
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import org.slf4j.LoggerFactory
import javax.inject.Inject
import kotlin.math.min

/**
 * Decides when to next try reconnecting the devices waiting for it. The first attempt waits for the lowest
 * reconnection delay of their coordinators, and each one after that twice as long as the last, up to 64 seconds. No
 * attempt is added while one is scheduled, and the back-off starts over once every device is initialized.
 */
class GetReconnectDelayUseCase @Inject constructor(
    private val backoffRepository: ReconnectBackoffRepository,
) {
    /**
     * @param devices the devices the service handles
     */
    suspend operator fun invoke(devices: List<GBDevice>): ReconnectDelay {
        val backoff = backoffRepository.getBackoff()
        var delay = backoff.delayMillis
        var scheduleAutoConnect = false
        var allDevicesInitialized = true
        for (device in devices) {
            if (!device.isInitialized) {
                allDevicesInitialized = false
                if (device.state == GBDevice.State.WAITING_FOR_RECONNECT) {
                    scheduleAutoConnect = true
                    if (!backoff.backingOff) {
                        delay = min(delay, device.deviceCoordinator.reconnectionDelay)
                    }
                }
            }
        }

        if (allDevicesInitialized) {
            LOG.info("will reset connection delay, all devices are initialized!")
            backoffRepository.setBackoff(backoff.copy(delayMillis = Int.MAX_VALUE, backingOff = false))
            return ReconnectDelay.Reset
        }
        if (scheduleAutoConnect && !backoff.scheduled) {
            backoffRepository.setBackoff(
                ReconnectBackoff(delayMillis = min(delay * 2, MAX_DELAY_MS), backingOff = true, scheduled = true),
            )
            return ReconnectDelay.Schedule(delay)
        }
        backoffRepository.setBackoff(backoff.copy(delayMillis = delay))
        return ReconnectDelay.Unchanged
    }

    private companion object {
        val LOG = LoggerFactory.getLogger(GetReconnectDelayUseCase::class.java)
        const val MAX_DELAY_MS = 64000
    }
}
