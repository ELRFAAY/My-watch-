package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ReconnectBackoffRepository
import nodomain.freeyourgadget.gadgetbridge.bluetooth.data.BluetoothAdapterRepository
import nodomain.freeyourgadget.gadgetbridge.bluetooth.data.BluetoothAdapterState
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import org.slf4j.LoggerFactory
import javax.inject.Inject

/**
 * The devices to reconnect when a timed reconnect attempt is due: those waiting for reconnect, with Bluetooth on.
 * The attempt is then no longer scheduled, so the next change in the devices can schedule another.
 */
class GetDevicesToReconnectUseCase @Inject constructor(
    private val backoffRepository: ReconnectBackoffRepository,
    private val bluetoothAdapter: BluetoothAdapterRepository,
) {
    /**
     * @param devices the devices the service handles
     */
    suspend operator fun invoke(devices: List<GBDevice>): List<GBDevice> {
        backoffRepository.setBackoff(backoffRepository.getBackoff().copy(scheduled = false))
        if (bluetoothAdapter.getAdapterState() != BluetoothAdapterState.ON) {
            LOG.info("Bluetooth adapter is disabled - not re-connecting")
            return emptyList()
        }
        return devices.filter { device ->
            (device.state == GBDevice.State.WAITING_FOR_RECONNECT).also { waiting ->
                if (waiting) {
                    LOG.info("time based re-connect to {} ({})", device.address, device.name)
                }
            }
        }
    }

    private companion object {
        val LOG = LoggerFactory.getLogger(GetDevicesToReconnectUseCase::class.java)
    }
}
