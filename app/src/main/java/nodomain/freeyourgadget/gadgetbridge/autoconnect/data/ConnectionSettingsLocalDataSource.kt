package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import nodomain.freeyourgadget.gadgetbridge.di.DefaultPrefs
import nodomain.freeyourgadget.gadgetbridge.util.Prefs
import nodomain.freeyourgadget.gadgetbridge.util.preferences.ScopedPrefsProvider
import javax.inject.Inject

/**
 * Stores the "Connection and auto-start" settings: the global ones in the app's default [SharedPreferences], the
 * per-device ones in each device's file. Only this class knows their keys and stored values.
 *
 * Reads are tolerant of the stored type in the same way as [Prefs], e.g. a number stored as a string is parsed.
 */
class ConnectionSettingsLocalDataSource @Inject constructor(
    @DefaultPrefs private val preferences: SharedPreferences,
    private val scopedPrefs: ScopedPrefsProvider,
) {
    private val prefs = Prefs(preferences)

    fun getAutoStartOnBoot(): Boolean = prefs.getBoolean(PREF_AUTO_START_ON_BOOT, true)

    fun getAutoConnectOnBluetooth(): Boolean = prefs.getBoolean(PREF_AUTO_CONNECT_ON_BLUETOOTH, false)

    fun getReconnectOnlyToConnected(): Boolean = prefs.getBoolean(PREF_RECONNECT_ONLY_TO_CONNECTED, true)

    fun getReconnectByScan(): Boolean = prefs.getBoolean(PREF_RECONNECT_BY_SCAN, DEFAULT_RECONNECT_BY_SCAN)

    /**
     * The addresses of the devices Gadgetbridge last tried to connect to.
     */
    fun getLastDeviceAddresses(): Set<String> = prefs.getStringSet(PREF_LAST_DEVICE_ADDRESSES, emptySet()).toSet()

    fun addLastDeviceAddress(address: String) {
        val addresses = getLastDeviceAddresses()
        if (address !in addresses) {
            preferences.edit { putStringSet(PREF_LAST_DEVICE_ADDRESSES, addresses + address) }
        }
    }

    /**
     * When the service last reconnected after a restart, in epoch milliseconds, or 0 if it never did.
     */
    fun getLastRestartReconnect(): Long = prefs.getLong(PREF_LAST_RESTART_RECONNECT, 0)

    fun setLastRestartReconnect(millis: Long) {
        preferences.edit { putLong(PREF_LAST_RESTART_RECONNECT, millis) }
    }

    fun getAutoReconnect(address: String): Boolean =
        devicePrefs(address).getBoolean(PREF_DEVICE_AUTO_RECONNECT, DEFAULT_AUTO_RECONNECT)

    /**
     * Whether to connect to the device when it connects to the phone on its own.
     */
    fun getConnectBack(address: String): Boolean = devicePrefs(address).getBoolean(PREF_DEVICE_CONNECT_BACK, true)

    /**
     * The address of the device whose link coming up connects this one, or null if there is none.
     */
    fun getConnectByTrigger(address: String): String? =
        devicePrefs(address).getString(PREF_DEVICE_CONNECT_BY_TRIGGER, NO_TRIGGER_DEVICE)
            .takeUnless { it == NO_TRIGGER_DEVICE }

    /**
     * The weakest signal, in dBm, at which a sighting of a beacon counts.
     */
    fun getScannableRssiThreshold(address: String): Int = devicePrefs(address).getInt(PREF_DEVICE_SCANNABLE_RSSI, -100)

    /**
     * How long a beacon stays seen after a sighting, in seconds.
     */
    fun getScannableDebounceSeconds(address: String): Long =
        devicePrefs(address).getLong(PREF_DEVICE_SCANNABLE_DEBOUNCE, 60)

    /**
     * How long a beacon must have gone unseen before a sighting counts again, in seconds.
     */
    fun getScannableUnseenSeconds(address: String): Long = devicePrefs(address).getLong(PREF_DEVICE_SCANNABLE_UNSEEN, 0)

    /**
     * Emits whenever one of the global settings changes while the flow is collected.
     */
    fun settingsChanges(): Flow<Unit> = changedKeys(preferences)
        .filter { it == null || it in SETTINGS_KEYS }
        .map { }

    /**
     * Emits whenever one of the device's settings changes while the flow is collected.
     */
    fun deviceSettingsChanges(address: String): Flow<Unit> =
        changedKeys(scopedPrefs.getDeviceSpecificSharedPrefs(address))
            .filter { it == null || it in DEVICE_SETTINGS_KEYS }
            .map { }

    /**
     * Emits whenever the device's auto-reconnect setting changes while the flow is collected.
     */
    fun autoReconnectChanges(address: String): Flow<Unit> =
        changedKeys(scopedPrefs.getDeviceSpecificSharedPrefs(address))
            .filter { it == null || it == PREF_DEVICE_AUTO_RECONNECT }
            .map { }

    private fun devicePrefs(address: String) = Prefs(scopedPrefs.getDeviceSpecificSharedPrefs(address))

    /**
     * The keys of [file] that change while the flow is collected. A null key means that the file was cleared, which
     * is only reported on Android 11 and later.
     */
    private fun changedKeys(file: SharedPreferences): Flow<String?> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> trySend(key) }
        file.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { file.unregisterOnSharedPreferenceChangeListener(listener) }
    }.buffer(Channel.UNLIMITED)

    companion object {
        const val PREF_AUTO_START_ON_BOOT = "general_autostartonboot"
        const val PREF_AUTO_CONNECT_ON_BLUETOOTH = "general_autoconnectonbluetooth"
        const val PREF_RECONNECT_ONLY_TO_CONNECTED = "general_reconnectonlytoconnected"
        const val PREF_RECONNECT_BY_SCAN = "prefs_general_key_auto_reconnect_scan"
        const val PREF_LAST_DEVICE_ADDRESSES = "last_device_addresses"
        const val PREF_LAST_RESTART_RECONNECT = "last_restart_reconnect_ts"

        const val PREF_DEVICE_AUTO_RECONNECT = "prefs_key_device_auto_reconnect"
        const val PREF_DEVICE_CONNECT_BACK = "prefs_key_device_reconnect_on_acl"
        const val PREF_DEVICE_CONNECT_BY_TRIGGER = "prefs_key_device_connect_by_trigger"
        const val PREF_DEVICE_SCANNABLE_RSSI = "devicesetting_scannable_rssi"
        const val PREF_DEVICE_SCANNABLE_DEBOUNCE = "devicesetting_scannable_debounce"
        const val PREF_DEVICE_SCANNABLE_UNSEEN = "devicesetting_scannable_unseen"

        const val DEFAULT_AUTO_RECONNECT = true
        const val DEFAULT_RECONNECT_BY_SCAN = false

        private const val NO_TRIGGER_DEVICE = "none"

        private val SETTINGS_KEYS = setOf(
            PREF_AUTO_START_ON_BOOT,
            PREF_AUTO_CONNECT_ON_BLUETOOTH,
            PREF_RECONNECT_ONLY_TO_CONNECTED,
            PREF_RECONNECT_BY_SCAN,
            PREF_LAST_DEVICE_ADDRESSES,
            PREF_LAST_RESTART_RECONNECT,
        )

        private val DEVICE_SETTINGS_KEYS = setOf(
            PREF_DEVICE_AUTO_RECONNECT,
            PREF_DEVICE_CONNECT_BACK,
            PREF_DEVICE_CONNECT_BY_TRIGGER,
            PREF_DEVICE_SCANNABLE_RSSI,
            PREF_DEVICE_SCANNABLE_DEBOUNCE,
            PREF_DEVICE_SCANNABLE_UNSEEN,
        )
    }
}
