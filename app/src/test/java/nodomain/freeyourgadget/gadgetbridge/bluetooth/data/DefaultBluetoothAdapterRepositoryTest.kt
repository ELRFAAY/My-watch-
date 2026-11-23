package nodomain.freeyourgadget.gadgetbridge.bluetooth.data

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class DefaultBluetoothAdapterRepositoryTest {
    private val dataSource = mockk<BluetoothAdapterLocalDataSource>()
    private val repository = DefaultBluetoothAdapterRepository(dataSource)

    @Test
    fun adapterStateComesFromTheDataSource() = runTest {
        every { dataSource.getAdapterState() } returns BluetoothAdapterState.OFF

        assertEquals(BluetoothAdapterState.OFF, repository.getAdapterState())
    }
}
