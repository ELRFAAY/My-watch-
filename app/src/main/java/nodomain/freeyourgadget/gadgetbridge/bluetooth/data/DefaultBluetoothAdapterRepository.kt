package nodomain.freeyourgadget.gadgetbridge.bluetooth.data

import javax.inject.Inject

class DefaultBluetoothAdapterRepository @Inject constructor(
    private val dataSource: BluetoothAdapterLocalDataSource,
) : BluetoothAdapterRepository {
    override suspend fun getAdapterState(): BluetoothAdapterState = dataSource.getAdapterState()
}
