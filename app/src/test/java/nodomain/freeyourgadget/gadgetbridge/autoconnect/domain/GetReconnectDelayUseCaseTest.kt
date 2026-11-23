package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.InMemoryReconnectBackoffRepository
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ReconnectBackoff
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class GetReconnectDelayUseCaseTest {
    private val backoff = InMemoryReconnectBackoffRepository()
    private val useCase = GetReconnectDelayUseCase(backoff)

    private fun device(state: GBDevice.State, reconnectionDelay: Int = 4000): GBDevice = mockk {
        every { isInitialized } returns (state == GBDevice.State.INITIALIZED)
        every { this@mockk.state } returns state
        every { deviceCoordinator.reconnectionDelay } returns reconnectionDelay
    }

    /**
     * What the reconnect timer going off does to the back-off.
     */
    private fun timerWentOff() {
        backoff.setBackoff(backoff.getBackoff().copy(scheduled = false))
    }

    @Test
    fun nothingWhileNoDeviceIsWaitingForReconnect() = runTest {
        assertEquals(ReconnectDelay.Unchanged, useCase(listOf(device(GBDevice.State.CONNECTING))))
        assertEquals(ReconnectBackoff(Int.MAX_VALUE, backingOff = false, scheduled = false), backoff.getBackoff())
    }

    @Test
    fun theFirstAttemptUsesTheLowestDelayOfTheWaitingDevices() = runTest {
        val devices = listOf(
            device(GBDevice.State.WAITING_FOR_RECONNECT, reconnectionDelay = 8000),
            device(GBDevice.State.WAITING_FOR_RECONNECT, reconnectionDelay = 2000),
            device(GBDevice.State.NOT_CONNECTED, reconnectionDelay = 1000),
        )

        assertEquals(ReconnectDelay.Schedule(2000), useCase(devices))
        assertEquals(ReconnectBackoff(4000, backingOff = true, scheduled = true), backoff.getBackoff())
    }

    @Test
    fun noOtherAttemptWhileOneIsScheduled() = runTest {
        val devices = listOf(device(GBDevice.State.WAITING_FOR_RECONNECT))
        useCase(devices)

        assertEquals(ReconnectDelay.Unchanged, useCase(devices))
        assertEquals(ReconnectBackoff(8000, backingOff = true, scheduled = true), backoff.getBackoff())
    }

    @Test
    fun theDelayDoublesPerAttemptUpTo64Seconds() = runTest {
        val devices = listOf(device(GBDevice.State.WAITING_FOR_RECONNECT, reconnectionDelay = 4000))
        val delays = (1..6).map {
            val delay = useCase(devices)
            timerWentOff()
            delay
        }

        assertEquals(
            listOf(4000, 8000, 16000, 32000, 64000, 64000).map { ReconnectDelay.Schedule(it) },
            delays,
        )
    }

    @Test
    fun theDevicesOwnDelaysAreIgnoredWhileBackingOff() = runTest {
        useCase(listOf(device(GBDevice.State.WAITING_FOR_RECONNECT, reconnectionDelay = 4000)))
        timerWentOff()

        assertEquals(
            ReconnectDelay.Schedule(8000),
            useCase(listOf(device(GBDevice.State.WAITING_FOR_RECONNECT, reconnectionDelay = 1000))),
        )
    }

    @Test
    fun resetOnceEveryDeviceIsInitialized() = runTest {
        useCase(listOf(device(GBDevice.State.WAITING_FOR_RECONNECT)))

        assertEquals(ReconnectDelay.Reset, useCase(listOf(device(GBDevice.State.INITIALIZED))))
        assertEquals(ReconnectBackoff(Int.MAX_VALUE, backingOff = false, scheduled = true), backoff.getBackoff())
    }

    @Test
    fun resetWithNoDevices() = runTest {
        assertEquals(ReconnectDelay.Reset, useCase(emptyList()))
    }

    @Test
    fun theDelayStartsAgainFromTheDevicesAfterAReset() = runTest {
        val devices = listOf(device(GBDevice.State.WAITING_FOR_RECONNECT, reconnectionDelay = 4000))
        useCase(devices)
        timerWentOff()
        useCase(listOf(device(GBDevice.State.INITIALIZED)))

        assertEquals(ReconnectDelay.Schedule(4000), useCase(devices))
    }
}
