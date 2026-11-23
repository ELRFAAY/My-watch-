package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.DeviceConnectionSettings
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.InMemorySightingRepository
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals

class EvaluateSightingUseCaseTest {
    private val deviceManager = mockk<DeviceManager>()
    private val connectionSettings = mockk<ConnectionSettingsRepository>()
    private val sightings = InMemorySightingRepository()
    private var now = START
    private val clock = mockk<Clock> {
        every { millis() } answers { now }
        every { zone } returns ZoneOffset.UTC
        every { instant() } answers { Instant.ofEpochMilli(now) }
    }
    private val useCase = EvaluateSightingUseCase(deviceManager, connectionSettings, sightings, clock)

    private fun beacon(): GBDevice {
        val beacon = mockk<GBDevice> {
            every { address } returns ADDRESS
            every { deviceCoordinator.isConnectable } returns false
        }
        every { deviceManager.getDeviceByAddress(ADDRESS) } returns beacon
        every { connectionSettings.getDeviceSettings(ADDRESS) } returns flowOf(
            DeviceConnectionSettings(
                autoReconnect = true,
                connectBack = true,
                connectByTriggerAddress = null,
                scannableRssiThreshold = -80,
                scannableDebounceSeconds = 30,
                scannableUnseenSeconds = 120,
            ),
        )
        return beacon
    }

    @Test
    fun anUnknownDeviceIsIgnored() = runTest {
        every { deviceManager.getDeviceByAddress(ADDRESS) } returns null

        assertEquals(SightingDecision.Ignore, useCase(ADDRESS, rssi = -50))
    }

    @Test
    fun aConnectableDeviceIsConnected() = runTest {
        val device = mockk<GBDevice> { every { deviceCoordinator.isConnectable } returns true }
        every { deviceManager.getDeviceByAddress(ADDRESS) } returns device

        assertEquals(SightingDecision.Connect(device), useCase(ADDRESS, rssi = -50))
    }

    @Test
    fun aBeaconBelowTheThresholdIsIgnoredAndNotRemembered() = runTest {
        beacon()

        assertEquals(SightingDecision.Ignore, useCase(ADDRESS, rssi = -81))
        assertEquals(null, sightings.getLastSighting(ADDRESS))
    }

    @Test
    fun aBeaconSeenForTheFirstTimeIsMarkedAsSeenForItsDebounce() = runTest {
        val beacon = beacon()

        assertEquals(SightingDecision.MarkAsSeen(beacon, forMillis = 30_000), useCase(ADDRESS, rssi = -80))
        assertEquals(START, sightings.getLastSighting(ADDRESS))
    }

    @Test
    fun aBeaconSeenTooRecentlyIsIgnoredButRemembered() = runTest {
        beacon()
        useCase(ADDRESS, rssi = -50)
        now = START + 119_999

        assertEquals(SightingDecision.Ignore, useCase(ADDRESS, rssi = -50))
        assertEquals(START + 119_999, sightings.getLastSighting(ADDRESS))
    }

    @Test
    fun aBeaconUnseenLongEnoughIsMarkedAsSeenAgain() = runTest {
        val beacon = beacon()
        useCase(ADDRESS, rssi = -50)
        now = START + 120_000

        assertEquals(SightingDecision.MarkAsSeen(beacon, forMillis = 30_000), useCase(ADDRESS, rssi = -50))
    }

    @Test
    fun theUnseenTimeCountsFromTheExpiry() = runTest {
        val beacon = beacon()
        useCase(ADDRESS, rssi = -50)
        now = START + 30_000
        ExpireSightingUseCase(sightings, clock)(beacon.address)
        now = START + 120_000

        assertEquals(SightingDecision.Ignore, useCase(ADDRESS, rssi = -50))
    }

    private companion object {
        const val START = 1_800_000_000_000L
        const val ADDRESS = "AA:BB:CC:DD:EE:01"
    }
}
