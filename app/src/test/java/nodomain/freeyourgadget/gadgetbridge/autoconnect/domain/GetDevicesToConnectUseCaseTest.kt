package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettings
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class GetDevicesToConnectUseCaseTest {
    private val connectionSettings = mockk<ConnectionSettingsRepository>()
    private val deviceManager = mockk<DeviceManager>()
    private val useCase = GetDevicesToConnectUseCase(connectionSettings, deviceManager)

    private fun device(address: String, autoReconnect: Boolean = true): GBDevice {
        every { connectionSettings.getAutoReconnect(address) } returns flowOf(autoReconnect)
        return mockk { every { this@mockk.address } returns address }
    }

    private fun stubSettings(reconnectOnlyToConnected: Boolean, lastDeviceAddresses: Set<String>) {
        every { connectionSettings.settings } returns flowOf(
            ConnectionSettings(
                autoStartOnBoot = true,
                autoConnectOnBluetooth = false,
                reconnectOnlyToConnected = reconnectOnlyToConnected,
                reconnectByScan = false,
                lastDeviceAddresses = lastDeviceAddresses,
                lastRestartReconnectMillis = 0,
            ),
        )
    }

    @Test
    fun nothingWithoutDevices() = runTest {
        stubSettings(reconnectOnlyToConnected = false, lastDeviceAddresses = emptySet())
        every { deviceManager.devices } returns emptyList()

        assertEquals(emptyList<GBDevice>(), useCase())
    }

    @Test
    fun onlyTheLastDevicesWhenReconnectingOnlyToConnectedOnes() = runTest {
        stubSettings(reconnectOnlyToConnected = true, lastDeviceAddresses = setOf(ADDRESS))
        val device = device(ADDRESS)
        every { deviceManager.devices } returns listOf(device, device(OTHER_ADDRESS))

        assertEquals(listOf(device), useCase())
    }

    @Test
    fun nothingWhenReconnectingOnlyToConnectedOnesAndNoneWasConnected() = runTest {
        stubSettings(reconnectOnlyToConnected = true, lastDeviceAddresses = emptySet())
        every { deviceManager.devices } returns listOf(device(ADDRESS))

        assertEquals(emptyList<GBDevice>(), useCase())
    }

    @Test
    fun everyDeviceOtherwise() = runTest {
        stubSettings(reconnectOnlyToConnected = false, lastDeviceAddresses = setOf(ADDRESS))
        val device = device(ADDRESS)
        val other = device(OTHER_ADDRESS)
        every { deviceManager.devices } returns listOf(device, other)

        assertEquals(listOf(device, other), useCase())
    }

    @Test
    fun notTheDevicesWithAutoReconnectOff() = runTest {
        stubSettings(reconnectOnlyToConnected = false, lastDeviceAddresses = emptySet())
        val device = device(ADDRESS)
        every { deviceManager.devices } returns listOf(device, device(OTHER_ADDRESS, autoReconnect = false))

        assertEquals(listOf(device), useCase())
    }

    private companion object {
        const val ADDRESS = "AA:BB:CC:DD:EE:01"
        const val OTHER_ADDRESS = "AA:BB:CC:DD:EE:02"
    }
}
