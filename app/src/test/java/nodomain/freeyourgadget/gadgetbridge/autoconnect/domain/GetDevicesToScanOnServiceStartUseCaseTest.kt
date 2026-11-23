package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettings
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.InMemorySightingRepository
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceCoordinator
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GetDevicesToScanOnServiceStartUseCaseTest {
    private val connectionSettings = mockk<ConnectionSettingsRepository>()
    private val deviceManager = mockk<DeviceManager>()
    private val sightings = InMemorySightingRepository()
    private val useCase = GetDevicesToScanOnServiceStartUseCase(connectionSettings, deviceManager, sightings)

    private fun device(
        address: String,
        usesBluetoothLE: Boolean = true,
        state: GBDevice.State = GBDevice.State.NOT_CONNECTED,
        autoReconnect: Boolean = true,
    ): GBDevice {
        every { connectionSettings.getAutoReconnect(address) } returns flowOf(autoReconnect)
        val connectionType =
            if (usesBluetoothLE) DeviceCoordinator.ConnectionType.BLE else DeviceCoordinator.ConnectionType.BT_CLASSIC
        return mockk {
            every { this@mockk.address } returns address
            every { this@mockk.state } returns state
            every { deviceCoordinator.connectionType } returns connectionType
        }
    }

    private fun stubSettings(reconnectByScan: Boolean) {
        every { connectionSettings.settings } returns flowOf(
            ConnectionSettings(
                autoStartOnBoot = true,
                autoConnectOnBluetooth = false,
                reconnectOnlyToConnected = true,
                reconnectByScan = reconnectByScan,
                lastDeviceAddresses = emptySet(),
                lastRestartReconnectMillis = 0,
            ),
        )
    }

    @Test
    fun noScanWhenReconnectingByScanIsOff() = runTest {
        stubSettings(reconnectByScan = false)
        every { deviceManager.devices } returns listOf(device(ADDRESS))

        assertEquals(ScanOnServiceStart(reconnectByScan = false, devices = emptyList()), useCase())
    }

    @Test
    fun theDisconnectedBleDevicesWithAutoReconnect() = runTest {
        stubSettings(reconnectByScan = true)
        val device = device(ADDRESS)
        every { deviceManager.devices } returns listOf(
            device(CLASSIC_ADDRESS, usesBluetoothLE = false),
            device(CONNECTED_ADDRESS, state = GBDevice.State.INITIALIZED),
            device,
            device(NO_AUTO_RECONNECT_ADDRESS, autoReconnect = false),
        )

        assertEquals(ScanOnServiceStart(reconnectByScan = true, devices = listOf(device)), useCase())
    }

    @Test
    fun theSightingsAreForgotten() = runTest {
        stubSettings(reconnectByScan = false)
        every { deviceManager.devices } returns emptyList()
        sightings.setLastSighting(ADDRESS, 1000L)

        useCase()

        assertNull(sightings.getLastSighting(ADDRESS))
    }

    private companion object {
        const val ADDRESS = "AA:BB:CC:DD:EE:01"
        const val CLASSIC_ADDRESS = "AA:BB:CC:DD:EE:02"
        const val CONNECTED_ADDRESS = "AA:BB:CC:DD:EE:03"
        const val NO_AUTO_RECONNECT_ADDRESS = "AA:BB:CC:DD:EE:04"
    }
}
