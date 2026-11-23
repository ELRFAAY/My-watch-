package nodomain.freeyourgadget.gadgetbridge.bluetooth.data

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class BluetoothAdapterLocalDataSourceTest {
    private val context = mockk<Context>()
    private val dataSource = BluetoothAdapterLocalDataSource(context)

    @Test
    fun missingWithoutABluetoothManager() {
        every { context.getSystemService(BluetoothManager::class.java) } returns null

        assertEquals(BluetoothAdapterState.MISSING, dataSource.getAdapterState())
    }

    @Test
    fun missingWithoutAnAdapter() {
        val manager = mockk<BluetoothManager> { every { adapter } returns null }
        every { context.getSystemService(BluetoothManager::class.java) } returns manager

        assertEquals(BluetoothAdapterState.MISSING, dataSource.getAdapterState())
    }

    @Test
    fun offWhenTheAdapterIsDisabled() {
        val adapter = mockk<BluetoothAdapter> { every { isEnabled } returns false }
        val manager = mockk<BluetoothManager> { every { this@mockk.adapter } returns adapter }
        every { context.getSystemService(BluetoothManager::class.java) } returns manager

        assertEquals(BluetoothAdapterState.OFF, dataSource.getAdapterState())
    }

    @Test
    fun onWhenTheAdapterIsEnabled() {
        val adapter = mockk<BluetoothAdapter> { every { isEnabled } returns true }
        val manager = mockk<BluetoothManager> { every { this@mockk.adapter } returns adapter }
        every { context.getSystemService(BluetoothManager::class.java) } returns manager

        assertEquals(BluetoothAdapterState.ON, dataSource.getAdapterState())
    }
}
