package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InMemorySightingRepositoryTest {
    private val repository = InMemorySightingRepository()

    @Test
    fun aDeviceNeverSeenHasNoSighting() {
        assertNull(repository.getLastSighting(ADDRESS))
    }

    @Test
    fun theLastSightingIsKeptPerDevice() {
        repository.setLastSighting(ADDRESS, 1000L)
        repository.setLastSighting(ADDRESS, 2000L)
        repository.setLastSighting(OTHER_ADDRESS, 3000L)

        assertEquals(2000L, repository.getLastSighting(ADDRESS))
        assertEquals(3000L, repository.getLastSighting(OTHER_ADDRESS))
    }

    @Test
    fun clearingForgetsEverySighting() {
        repository.setLastSighting(ADDRESS, 1000L)
        repository.setLastSighting(OTHER_ADDRESS, 3000L)

        repository.clear()

        assertNull(repository.getLastSighting(ADDRESS))
        assertNull(repository.getLastSighting(OTHER_ADDRESS))
    }

    private companion object {
        const val ADDRESS = "AA:BB:CC:DD:EE:FF"
        const val OTHER_ADDRESS = "11:22:33:44:55:66"
    }
}
