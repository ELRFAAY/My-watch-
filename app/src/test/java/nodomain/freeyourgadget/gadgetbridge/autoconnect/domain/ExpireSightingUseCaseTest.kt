package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import kotlinx.coroutines.test.runTest
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.InMemorySightingRepository
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals

class ExpireSightingUseCaseTest {
    private val sightings = InMemorySightingRepository()
    private val clock = Clock.fixed(Instant.ofEpochMilli(NOW), ZoneOffset.UTC)
    private val useCase = ExpireSightingUseCase(sightings, clock)

    @Test
    fun theBeaconCountsAsLastSeenWhenItsSightingExpires() = runTest {
        sightings.setLastSighting(ADDRESS, NOW - 30_000)

        useCase(ADDRESS)

        assertEquals(NOW, sightings.getLastSighting(ADDRESS))
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val ADDRESS = "AA:BB:CC:DD:EE:01"
    }
}
