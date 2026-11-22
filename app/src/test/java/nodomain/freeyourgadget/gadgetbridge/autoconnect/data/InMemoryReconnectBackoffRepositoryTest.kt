package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class InMemoryReconnectBackoffRepositoryTest {
    private val repository = InMemoryReconnectBackoffRepository()

    @Test
    fun startsWithNoDelayAndNothingScheduled() {
        assertEquals(
            ReconnectBackoff(delayMillis = Int.MAX_VALUE, backingOff = false, scheduled = false),
            repository.getBackoff(),
        )
    }

    @Test
    fun keepsTheLastBackoffSet() {
        val backoff = ReconnectBackoff(delayMillis = 8000, backingOff = true, scheduled = true)

        repository.setBackoff(backoff)

        assertEquals(backoff, repository.getBackoff())
    }
}
