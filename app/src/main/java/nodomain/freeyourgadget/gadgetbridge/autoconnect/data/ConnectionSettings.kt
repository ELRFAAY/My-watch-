package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

/**
 * The global "Connection and auto-start" settings.
 *
 * @property lastDeviceAddresses the devices Gadgetbridge last tried to connect to
 * @property lastRestartReconnectMillis when the service last reconnected after a restart, in epoch milliseconds, or 0
 */
data class ConnectionSettings(
    val autoStartOnBoot: Boolean,
    val autoConnectOnBluetooth: Boolean,
    val reconnectOnlyToConnected: Boolean,
    val reconnectByScan: Boolean,
    val lastDeviceAddresses: Set<String>,
    val lastRestartReconnectMillis: Long,
)
