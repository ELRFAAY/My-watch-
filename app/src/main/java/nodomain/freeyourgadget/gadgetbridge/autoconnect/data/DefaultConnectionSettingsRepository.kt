package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Reads are synchronous underneath, and each flow emits its current value from the collector's frame, so `first()`
 * returns without suspending.
 */
class DefaultConnectionSettingsRepository @Inject constructor(
    private val dataSource: ConnectionSettingsLocalDataSource,
) : ConnectionSettingsRepository {
    override val settings: Flow<ConnectionSettings> = flow {
        emit(readSettings())
        emitAll(dataSource.settingsChanges().map { readSettings() })
    }

    override fun getDeviceSettings(address: String): Flow<DeviceConnectionSettings> = flow {
        emit(readDeviceSettings(address))
        emitAll(dataSource.deviceSettingsChanges(address).map { readDeviceSettings(address) })
    }

    override fun getAutoReconnect(address: String): Flow<Boolean> = flow {
        emit(dataSource.getAutoReconnect(address))
        emitAll(dataSource.autoReconnectChanges(address).map { dataSource.getAutoReconnect(address) })
    }

    override suspend fun addLastDeviceAddress(address: String) {
        dataSource.addLastDeviceAddress(address)
    }

    override suspend fun setLastRestartReconnect(millis: Long) {
        dataSource.setLastRestartReconnect(millis)
    }

    private fun readSettings() = ConnectionSettings(
        autoStartOnBoot = dataSource.getAutoStartOnBoot(),
        autoConnectOnBluetooth = dataSource.getAutoConnectOnBluetooth(),
        reconnectOnlyToConnected = dataSource.getReconnectOnlyToConnected(),
        reconnectByScan = dataSource.getReconnectByScan(),
        lastDeviceAddresses = dataSource.getLastDeviceAddresses(),
        lastRestartReconnectMillis = dataSource.getLastRestartReconnect(),
    )

    private fun readDeviceSettings(address: String) = DeviceConnectionSettings(
        autoReconnect = dataSource.getAutoReconnect(address),
        connectBack = dataSource.getConnectBack(address),
        connectByTriggerAddress = dataSource.getConnectByTrigger(address),
        scannableRssiThreshold = dataSource.getScannableRssiThreshold(address),
        scannableDebounceSeconds = dataSource.getScannableDebounceSeconds(address),
        scannableUnseenSeconds = dataSource.getScannableUnseenSeconds(address),
    )
}
