package nodomain.freeyourgadget.gadgetbridge.bluetooth.data

import android.bluetooth.BluetoothManager
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Reads the state of the phone's Bluetooth adapter, the same adapter as `BluetoothAdapter.getDefaultAdapter()`.
 */
class BluetoothAdapterLocalDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun getAdapterState(): BluetoothAdapterState {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: return BluetoothAdapterState.MISSING
        return if (adapter.isEnabled) BluetoothAdapterState.ON else BluetoothAdapterState.OFF
    }
}
