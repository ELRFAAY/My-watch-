package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.DeviceConnectionSettings
import nodomain.freeyourgadget.gadgetbridge.bluetooth.data.BluetoothAdapterRepository
import nodomain.freeyourgadget.gadgetbridge.bluetooth.data.BluetoothAdapterState
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.DeviceService
import org.junit.jupiter.api.Test

class ConnectOnLinkUpUseCaseTest {
    private val deviceManager = mockk<DeviceManager>()
    private val deviceService = mockk<DeviceService>()
    private val connectionSettings = mockk<ConnectionSettingsRepository>()
    private val bluetoothAdapter = mockk<BluetoothAdapterRepository>()
    private val useCase = ConnectOnLinkUpUseCase(deviceManager, deviceService, connectionSettings, bluetoothAdapter)

    /**
     * A device whose connects go to the returned [DeviceService].
     */
    private fun device(
        address: String,
        state: GBDevice.State = GBDevice.State.NOT_CONNECTED,
        connectBack: Boolean = false,
        connectByTriggerAddress: String? = null,
    ): Pair<GBDevice, DeviceService> {
        val device = mockk<GBDevice> {
            every { this@mockk.address } returns address
            every { this@mockk.state } returns state
            every { aliasOrName } returns address
        }
        val forDevice = mockk<DeviceService>(relaxUnitFun = true)
        every { deviceService.forDevice(device) } returns forDevice
        every { connectionSettings.getDeviceSettings(address) } returns flowOf(
            DeviceConnectionSettings(
                autoReconnect = true,
                connectBack = connectBack,
                connectByTriggerAddress = connectByTriggerAddress,
                scannableRssiThreshold = -100,
                scannableDebounceSeconds = 60,
                scannableUnseenSeconds = 0,
            ),
        )
        return device to forDevice
    }

    private fun stubDevices(vararg devices: Pair<GBDevice, DeviceService>) {
        every { deviceManager.devices } returns devices.map { it.first }
        every { deviceManager.getDeviceByAddress(any()) } returns null
        devices.forEach { (device, _) ->
            val address = device.address
            every { deviceManager.getDeviceByAddress(address) } returns device
        }
    }

    private fun stubAdapter(state: BluetoothAdapterState) {
        coEvery { bluetoothAdapter.getAdapterState() } returns state
    }

    @Test
    fun triggeredDevicesAreConnectedWhateverTheAdapterState() = runTest {
        val triggered = device(TRIGGERED_ADDRESS, connectByTriggerAddress = ADDRESS)
        val notTriggered = device(OTHER_ADDRESS, connectByTriggerAddress = UNKNOWN_ADDRESS)
        stubDevices(triggered, notTriggered)
        stubAdapter(BluetoothAdapterState.MISSING)

        useCase(ADDRESS)

        verify { triggered.second.connect() }
        verify(exactly = 0) { notTriggered.second.connect() }
    }

    @Test
    fun anUnknownDeviceIsNotConnected() = runTest {
        val other = device(OTHER_ADDRESS, connectBack = true)
        stubDevices(other)
        stubAdapter(BluetoothAdapterState.ON)

        useCase(UNKNOWN_ADDRESS)

        verify(exactly = 0) { other.second.connect() }
    }

    @Test
    fun notConnectedWithoutAnAdapter() = runTest {
        val observed = device(ADDRESS, state = GBDevice.State.WAITING_FOR_RECONNECT, connectBack = true)
        stubDevices(observed)
        stubAdapter(BluetoothAdapterState.MISSING)

        useCase(ADDRESS)

        verify(exactly = 0) { observed.second.connect() }
    }

    @Test
    fun notConnectedWhenTheAdapterIsOff() = runTest {
        val observed = device(ADDRESS, state = GBDevice.State.WAITING_FOR_RECONNECT, connectBack = true)
        stubDevices(observed)
        stubAdapter(BluetoothAdapterState.OFF)

        useCase(ADDRESS)

        verify(exactly = 0) { observed.second.connect() }
    }

    @Test
    fun connectedWhenWaitingForReconnect() = runTest {
        val observed = device(ADDRESS, state = GBDevice.State.WAITING_FOR_RECONNECT)
        stubDevices(observed)
        stubAdapter(BluetoothAdapterState.ON)

        useCase(ADDRESS)

        verify { observed.second.connect() }
    }

    @Test
    fun connectedWhenWaitingForScan() = runTest {
        val observed = device(ADDRESS, state = GBDevice.State.WAITING_FOR_SCAN)
        stubDevices(observed)
        stubAdapter(BluetoothAdapterState.ON)

        useCase(ADDRESS)

        verify { observed.second.connect() }
    }

    @Test
    fun connectedWhenConnectBackIsOn() = runTest {
        val observed = device(ADDRESS, connectBack = true)
        stubDevices(observed)
        stubAdapter(BluetoothAdapterState.ON)

        useCase(ADDRESS)

        verify { observed.second.connect() }
    }

    @Test
    fun notConnectedWhenNeitherWaitingNorConnectingBack() = runTest {
        val observed = device(ADDRESS)
        stubDevices(observed)
        stubAdapter(BluetoothAdapterState.ON)

        useCase(ADDRESS)

        verify(exactly = 0) { observed.second.connect() }
    }

    private companion object {
        const val ADDRESS = "AA:BB:CC:DD:EE:01"
        const val TRIGGERED_ADDRESS = "AA:BB:CC:DD:EE:02"
        const val OTHER_ADDRESS = "AA:BB:CC:DD:EE:03"
        const val UNKNOWN_ADDRESS = "AA:BB:CC:DD:EE:04"
    }
}
