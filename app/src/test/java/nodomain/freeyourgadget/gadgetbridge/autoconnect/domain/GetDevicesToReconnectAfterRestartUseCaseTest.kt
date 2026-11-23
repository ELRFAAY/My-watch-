package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettings
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals

class GetDevicesToReconnectAfterRestartUseCaseTest {
    private val connectionSettings = mockk<ConnectionSettingsRepository>(relaxUnitFun = true)
    private val deviceManager = mockk<DeviceManager>()
    private val clock = Clock.fixed(Instant.ofEpochMilli(NOW), ZoneOffset.UTC)
    private val useCase = GetDevicesToReconnectAfterRestartUseCase(connectionSettings, deviceManager, clock)

    private fun device(address: String, autoReconnect: Boolean = true): GBDevice {
        every { connectionSettings.getAutoReconnect(address) } returns flowOf(autoReconnect)
        return mockk { every { this@mockk.address } returns address }
    }

    private fun stubSettings(
        autoConnectOnBluetooth: Boolean = true,
        lastDeviceAddresses: Set<String> = setOf(ADDRESS),
        lastRestartReconnectMillis: Long = 0,
    ) {
        every { connectionSettings.settings } returns flowOf(
            ConnectionSettings(
                autoStartOnBoot = true,
                autoConnectOnBluetooth = autoConnectOnBluetooth,
                reconnectOnlyToConnected = true,
                reconnectByScan = false,
                lastDeviceAddresses = lastDeviceAddresses,
                lastRestartReconnectMillis = lastRestartReconnectMillis,
            ),
        )
    }

    @Test
    fun nothingAfterACrash() = runTest {
        stubSettings()
        every { deviceManager.devices } returns listOf(device(ADDRESS))

        assertEquals(emptyList<GBDevice>(), useCase(previousProcessFailed = true) { false })
        coVerify(exactly = 0) { connectionSettings.setLastRestartReconnect(any()) }
    }

    @Test
    fun nothingWhenAutoConnectIsOff() = runTest {
        stubSettings(autoConnectOnBluetooth = false)
        every { deviceManager.devices } returns listOf(device(ADDRESS))

        assertEquals(emptyList<GBDevice>(), useCase(previousProcessFailed = false) { false })
        coVerify(exactly = 0) { connectionSettings.setLastRestartReconnect(any()) }
    }

    @Test
    fun nothingWithinTenMinutesOfTheLastRestartReconnect() = runTest {
        stubSettings(lastRestartReconnectMillis = NOW - TEN_MINUTES + 1)
        every { deviceManager.devices } returns listOf(device(ADDRESS))

        assertEquals(emptyList<GBDevice>(), useCase(previousProcessFailed = false) { false })
        coVerify(exactly = 0) { connectionSettings.setLastRestartReconnect(any()) }
    }

    @Test
    fun reconnectsTenMinutesAfterTheLastRestartReconnect() = runTest {
        stubSettings(lastRestartReconnectMillis = NOW - TEN_MINUTES)
        val device = device(ADDRESS)
        every { deviceManager.devices } returns listOf(device)

        assertEquals(listOf(device), useCase(previousProcessFailed = false) { false })
        coVerify { connectionSettings.setLastRestartReconnect(NOW) }
    }

    @Test
    fun reconnectsWhenTheLastRestartReconnectIsInTheFuture() = runTest {
        // The clock was set back since: the guard doesn't hold.
        stubSettings(lastRestartReconnectMillis = NOW + 1)
        val device = device(ADDRESS)
        every { deviceManager.devices } returns listOf(device)

        assertEquals(listOf(device), useCase(previousProcessFailed = false) { false })
        coVerify { connectionSettings.setLastRestartReconnect(NOW) }
    }

    @Test
    fun onlyTheLastDevicesWithAutoReconnectThatAreNotHandledYet() = runTest {
        stubSettings(lastDeviceAddresses = setOf(ADDRESS, NO_AUTO_RECONNECT_ADDRESS, HANDLED_ADDRESS))
        val device = device(ADDRESS)
        val handled = device(HANDLED_ADDRESS)
        every { deviceManager.devices } returns listOf(
            device(NOT_LAST_ADDRESS),
            device,
            device(NO_AUTO_RECONNECT_ADDRESS, autoReconnect = false),
            handled,
        )

        assertEquals(listOf(device), useCase(previousProcessFailed = false) { it == handled })
    }

    @Test
    fun theLoopGuardIsWrittenEvenWithNoDeviceToReconnect() = runTest {
        stubSettings(lastDeviceAddresses = emptySet())
        every { deviceManager.devices } returns listOf(device(ADDRESS))

        assertEquals(emptyList<GBDevice>(), useCase(previousProcessFailed = false) { false })
        coVerify { connectionSettings.setLastRestartReconnect(NOW) }
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val TEN_MINUTES = 10 * 60 * 1000L
        const val ADDRESS = "AA:BB:CC:DD:EE:01"
        const val NOT_LAST_ADDRESS = "AA:BB:CC:DD:EE:02"
        const val NO_AUTO_RECONNECT_ADDRESS = "AA:BB:CC:DD:EE:03"
        const val HANDLED_ADDRESS = "AA:BB:CC:DD:EE:04"
    }
}
