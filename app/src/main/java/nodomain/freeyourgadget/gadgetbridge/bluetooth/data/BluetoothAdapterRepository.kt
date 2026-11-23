package nodomain.freeyourgadget.gadgetbridge.bluetooth.data

/**
 * The state of the phone's Bluetooth adapter, for code that has no `Context`.
 */
interface BluetoothAdapterRepository {
    suspend fun getAdapterState(): BluetoothAdapterState
}
