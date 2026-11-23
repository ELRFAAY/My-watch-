package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import kotlinx.coroutines.flow.first
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository
import nodomain.freeyourgadget.gadgetbridge.bluetooth.data.BluetoothAdapterRepository
import nodomain.freeyourgadget.gadgetbridge.bluetooth.data.BluetoothAdapterState
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.DeviceService
import org.slf4j.LoggerFactory
import javax.inject.Inject

/**
 * Connects what a device's link coming up calls for: the devices it triggers, then, with Bluetooth on, the device
 * itself when it's waiting to reconnect or set to connect back.
 *
 * Unlike the other auto-connect use cases it connects rather than returning a decision, because the link comes up
 * through two app components: the ACL broadcast and the companion device service.
 */
class ConnectOnLinkUpUseCase @Inject constructor(
    private val deviceManager: DeviceManager,
    private val deviceService: DeviceService,
    private val connectionSettings: ConnectionSettingsRepository,
    private val bluetoothAdapter: BluetoothAdapterRepository,
) {
    /**
     * @param address the address of the device whose link came up, which may not be one of Gadgetbridge's
     */
    suspend operator fun invoke(address: String) {
        val gbDevice = deviceManager.getDeviceByAddress(address)
        connectTriggeredDevices(address)
        if (gbDevice == null) {
            LOG.debug("observed non-GB device {}", address)
            return
        }

        when (bluetoothAdapter.getAdapterState()) {
            BluetoothAdapterState.MISSING -> {
                LOG.warn("Bluetooth adapter not found - ignoring observed device")
                return
            }

            BluetoothAdapterState.OFF -> {
                LOG.warn("Bluetooth adapter is disabled - ignoring observed device")
                return
            }

            BluetoothAdapterState.ON -> Unit
        }

        val state = gbDevice.state
        if (state == GBDevice.State.WAITING_FOR_RECONNECT || state == GBDevice.State.WAITING_FOR_SCAN) {
            LOG.debug("re-connecting to observed device due to state {}", state)
        } else if (connectionSettings.getDeviceSettings(address).first().connectBack) {
            LOG.debug("re-connecting to observed device due DEVICE_CONNECT_BACK preference")
        } else {
            LOG.info("ignoring observed device {} {}", address, state)
            return
        }

        deviceService.forDevice(gbDevice).connect()
    }

    private suspend fun connectTriggeredDevices(address: String) {
        for (device in deviceManager.devices) {
            val triggerAddress = connectionSettings.getDeviceSettings(device.address).first().connectByTriggerAddress
            if (triggerAddress == address) {
                LOG.debug("device {} connect by trigger device: {}", device.aliasOrName, triggerAddress)
                deviceService.forDevice(device).connect()
            }
        }
    }

    private companion object {
        val LOG = LoggerFactory.getLogger(ConnectOnLinkUpUseCase::class.java)
    }
}
