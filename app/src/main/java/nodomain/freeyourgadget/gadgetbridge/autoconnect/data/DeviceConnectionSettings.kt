package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

/**
 * A device's connection settings.
 *
 * @property connectBack whether to connect to the device when it connects to the phone on its own
 * @property connectByTriggerAddress the device whose link coming up connects this one, or null if there is none
 * @property scannableRssiThreshold the weakest signal, in dBm, at which a sighting of a beacon counts
 * @property scannableDebounceSeconds how long a beacon stays seen after a sighting
 * @property scannableUnseenSeconds how long a beacon must have gone unseen before a sighting counts again
 */
data class DeviceConnectionSettings(
    val autoReconnect: Boolean,
    val connectBack: Boolean,
    val connectByTriggerAddress: String?,
    val scannableRssiThreshold: Int,
    val scannableDebounceSeconds: Long,
    val scannableUnseenSeconds: Long,
)
