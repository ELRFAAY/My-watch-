package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.InMemoryReconnectBackoffRepository
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ReconnectBackoff
import nodomain.freeyourgadget.gadgetbridge.bluetooth.data.BluetoothAdapterRepository
import nodomain.freeyourgadget.gadgetbridge.bluetooth.data.BluetoothAdapterState
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class GetDevicesToReconnectUseCaseTest {
    private val backoff = InMemoryReconnectBackoffRepository()
    private val bluetoothAdapter = mockk<BluetoothAdapterRepository>()
    private val useCase = GetDevicesToReconnectUseCase(backoff, bluetoothAdapter)

    private fun device(state: GBDevice.State): GBDevice = mockk {
        every { this@mockk.state } returns state
        every { address } returns "AA:BB:CC:DD:EE:01"
        every { name } returns "device"
    }

    @Test
    fun theDevicesWaitingForReconnect() = runTest {
        coEvery { bluetoothAdapter.getAdapterState() } returns BluetoothAdapterState.ON
        val waiting = device(GBDevice.State.WAITING_FOR_RECONNECT)

        assertEquals(listOf(waiting), useCase(listOf(device(GBDevice.State.NOT_CONNECTED), waiting)))
    }

    @Test
    fun nothingWhenTheAdapterIsOff() = runTest {
        coEvery { bluetoothAdapter.getAdapterState() } returns BluetoothAdapterState.OFF

        assertEquals(emptyList<GBDevice>(), useCase(listOf(device(GBDevice.State.WAITING_FOR_RECONNECT))))
    }

    @Test
    fun nothingWithoutAnAdapter() = runTest {
        coEvery { bluetoothAdapter.getAdapterState() } returns BluetoothAdapterState.MISSING

        assertEquals(emptyList<GBDevice>(), useCase(listOf(device(GBDevice.State.WAITING_FOR_RECONNECT))))
    }

    @Test
    fun theAttemptIsNoLongerScheduledWhateverTheAdapterState() = runTest {
        coEvery { bluetoothAdapter.getAdapterState() } returns BluetoothAdapterState.OFF
        backoff.setBackoff(ReconnectBackoff(8000, backingOff = true, scheduled = true))

        useCase(emptyList())

        assertFalse(backoff.getBackoff().scheduled)
        assertEquals(8000, backoff.getBackoff().delayMillis)
    }
}
