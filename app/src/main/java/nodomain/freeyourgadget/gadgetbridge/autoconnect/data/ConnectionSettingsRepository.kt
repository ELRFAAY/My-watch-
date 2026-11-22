package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

import kotlinx.coroutines.flow.Flow

/**
 * The "Connection and auto-start" settings. Each flow emits the current value first and then every change, so read
 * once with `first()`.
 */
interface ConnectionSettingsRepository {
    val settings: Flow<ConnectionSettings>

    fun getDeviceSettings(address: String): Flow<DeviceConnectionSettings>

    /**
     * The device's auto-reconnect setting, which emits again only when that setting changes.
     */
    fun getAutoReconnect(address: String): Flow<Boolean>

    /**
     * Records that Gadgetbridge tried to connect to the device.
     */
    suspend fun addLastDeviceAddress(address: String)

    suspend fun setLastRestartReconnect(millis: Long)
}
