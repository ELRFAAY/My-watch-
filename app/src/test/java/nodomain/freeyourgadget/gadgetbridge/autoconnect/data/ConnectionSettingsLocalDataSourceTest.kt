package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_AUTO_CONNECT_ON_BLUETOOTH
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_AUTO_START_ON_BOOT
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_DEVICE_AUTO_RECONNECT
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_DEVICE_CONNECT_BACK
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_DEVICE_CONNECT_BY_TRIGGER
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_DEVICE_SCANNABLE_DEBOUNCE
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_DEVICE_SCANNABLE_RSSI
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_DEVICE_SCANNABLE_UNSEEN
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_LAST_DEVICE_ADDRESSES
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_LAST_RESTART_RECONNECT
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_RECONNECT_BY_SCAN
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_RECONNECT_ONLY_TO_CONNECTED
import nodomain.freeyourgadget.gadgetbridge.util.preferences.ScopedPrefsProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ConnectionSettingsLocalDataSourceTest {
    private lateinit var preferences: SharedPreferences
    private lateinit var devicePreferences: SharedPreferences
    private lateinit var dataSource: ConnectionSettingsLocalDataSource

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        val scopedPrefs = ScopedPrefsProvider(context)
        preferences = context.getSharedPreferences("connection_settings_test", Context.MODE_PRIVATE)
        devicePreferences = scopedPrefs.getDeviceSpecificSharedPrefs(ADDRESS)
        dataSource = ConnectionSettingsLocalDataSource(preferences, scopedPrefs)
    }

    private fun store(action: SharedPreferences.Editor.() -> Unit) = preferences.edit(commit = true, action)

    private fun storeForDevice(action: SharedPreferences.Editor.() -> Unit) =
        devicePreferences.edit(commit = true, action)

    private fun countEmissions(flow: Flow<Unit>, block: () -> Unit): Int {
        var count = 0
        val collection = flow.onEach { count++ }.launchIn(CoroutineScope(Dispatchers.Main.immediate))
        block()
        collection.cancel()
        return count
    }

    @Test
    fun keysMatchTheStoredOnes() {
        // The settings screens and backups name these keys as literals.
        assertEquals("general_autostartonboot", PREF_AUTO_START_ON_BOOT)
        assertEquals("general_autoconnectonbluetooth", PREF_AUTO_CONNECT_ON_BLUETOOTH)
        assertEquals("general_reconnectonlytoconnected", PREF_RECONNECT_ONLY_TO_CONNECTED)
        assertEquals("prefs_general_key_auto_reconnect_scan", PREF_RECONNECT_BY_SCAN)
        assertEquals("last_device_addresses", PREF_LAST_DEVICE_ADDRESSES)
        assertEquals("last_restart_reconnect_ts", PREF_LAST_RESTART_RECONNECT)
        assertEquals("prefs_key_device_auto_reconnect", PREF_DEVICE_AUTO_RECONNECT)
        assertEquals("prefs_key_device_reconnect_on_acl", PREF_DEVICE_CONNECT_BACK)
        assertEquals("prefs_key_device_connect_by_trigger", PREF_DEVICE_CONNECT_BY_TRIGGER)
        assertEquals("devicesetting_scannable_rssi", PREF_DEVICE_SCANNABLE_RSSI)
        assertEquals("devicesetting_scannable_debounce", PREF_DEVICE_SCANNABLE_DEBOUNCE)
        assertEquals("devicesetting_scannable_unseen", PREF_DEVICE_SCANNABLE_UNSEEN)
    }

    @Test
    fun defaults() {
        assertTrue(dataSource.getAutoStartOnBoot())
        assertFalse(dataSource.getAutoConnectOnBluetooth())
        assertTrue(dataSource.getReconnectOnlyToConnected())
        assertFalse(dataSource.getReconnectByScan())
        assertEquals(emptySet<String>(), dataSource.getLastDeviceAddresses())
        assertEquals(0L, dataSource.getLastRestartReconnect())
        assertTrue(dataSource.getAutoReconnect(ADDRESS))
        assertTrue(dataSource.getConnectBack(ADDRESS))
        assertNull(dataSource.getConnectByTrigger(ADDRESS))
        assertEquals(-100, dataSource.getScannableRssiThreshold(ADDRESS))
        assertEquals(60L, dataSource.getScannableDebounceSeconds(ADDRESS))
        assertEquals(0L, dataSource.getScannableUnseenSeconds(ADDRESS))
    }

    @Test
    fun storedValuesAreRead() {
        store {
            putBoolean(PREF_AUTO_START_ON_BOOT, false)
            putBoolean(PREF_AUTO_CONNECT_ON_BLUETOOTH, true)
            putBoolean(PREF_RECONNECT_ONLY_TO_CONNECTED, false)
            putBoolean(PREF_RECONNECT_BY_SCAN, true)
            putStringSet(PREF_LAST_DEVICE_ADDRESSES, setOf(ADDRESS))
            putLong(PREF_LAST_RESTART_RECONNECT, 1234L)
        }
        storeForDevice {
            putBoolean(PREF_DEVICE_AUTO_RECONNECT, false)
            putBoolean(PREF_DEVICE_CONNECT_BACK, false)
            putString(PREF_DEVICE_CONNECT_BY_TRIGGER, OTHER_ADDRESS)
        }

        assertFalse(dataSource.getAutoStartOnBoot())
        assertTrue(dataSource.getAutoConnectOnBluetooth())
        assertFalse(dataSource.getReconnectOnlyToConnected())
        assertTrue(dataSource.getReconnectByScan())
        assertEquals(setOf(ADDRESS), dataSource.getLastDeviceAddresses())
        assertEquals(1234L, dataSource.getLastRestartReconnect())
        assertFalse(dataSource.getAutoReconnect(ADDRESS))
        assertFalse(dataSource.getConnectBack(ADDRESS))
        assertEquals(OTHER_ADDRESS, dataSource.getConnectByTrigger(ADDRESS))
    }

    @Test
    fun scannableSettingsStoredAsStringsAreParsed() {
        // The beacon settings are edit-text preferences, which store strings.
        storeForDevice {
            putString(PREF_DEVICE_SCANNABLE_RSSI, "-70")
            putString(PREF_DEVICE_SCANNABLE_DEBOUNCE, "30")
            putString(PREF_DEVICE_SCANNABLE_UNSEEN, "120")
        }

        assertEquals(-70, dataSource.getScannableRssiThreshold(ADDRESS))
        assertEquals(30L, dataSource.getScannableDebounceSeconds(ADDRESS))
        assertEquals(120L, dataSource.getScannableUnseenSeconds(ADDRESS))
    }

    @Test
    fun noConnectByTriggerDeviceIsStoredAsNone() {
        storeForDevice { putString(PREF_DEVICE_CONNECT_BY_TRIGGER, "none") }

        assertNull(dataSource.getConnectByTrigger(ADDRESS))
    }

    @Test
    fun deviceSettingsAreReadFromTheDeviceFile() {
        store { putBoolean(PREF_DEVICE_AUTO_RECONNECT, false) }

        assertTrue(dataSource.getAutoReconnect(ADDRESS))
    }

    @Test
    fun addingALastDeviceAddressKeepsTheOthers() {
        store { putStringSet(PREF_LAST_DEVICE_ADDRESSES, setOf(OTHER_ADDRESS)) }

        dataSource.addLastDeviceAddress(ADDRESS)
        dataSource.addLastDeviceAddress(ADDRESS)

        assertEquals(setOf(OTHER_ADDRESS, ADDRESS), preferences.getStringSet(PREF_LAST_DEVICE_ADDRESSES, null))
    }

    @Test
    fun setLastRestartReconnectWritesItsKey() {
        dataSource.setLastRestartReconnect(5678L)

        assertEquals(5678L, preferences.getLong(PREF_LAST_RESTART_RECONNECT, 0))
    }

    @Test
    fun settingsChangesEmitForTheGlobalKeysOnly() {
        val count = countEmissions(dataSource.settingsChanges()) {
            store { putBoolean(PREF_AUTO_START_ON_BOOT, false) }
            store { putBoolean(PREF_AUTO_CONNECT_ON_BLUETOOTH, true) }
            store { putBoolean(PREF_RECONNECT_ONLY_TO_CONNECTED, false) }
            store { putBoolean(PREF_RECONNECT_BY_SCAN, true) }
            store { putStringSet(PREF_LAST_DEVICE_ADDRESSES, setOf(ADDRESS)) }
            store { putLong(PREF_LAST_RESTART_RECONNECT, 1L) }
            store { putString("other_key", "value") }
        }

        assertEquals(6, count)
    }

    @Test
    fun deviceSettingsChangesEmitForTheDeviceKeysOnly() {
        val count = countEmissions(dataSource.deviceSettingsChanges(ADDRESS)) {
            storeForDevice { putBoolean(PREF_DEVICE_AUTO_RECONNECT, false) }
            storeForDevice { putBoolean(PREF_DEVICE_CONNECT_BACK, false) }
            storeForDevice { putString(PREF_DEVICE_CONNECT_BY_TRIGGER, OTHER_ADDRESS) }
            storeForDevice { putString(PREF_DEVICE_SCANNABLE_RSSI, "-70") }
            storeForDevice { putString(PREF_DEVICE_SCANNABLE_DEBOUNCE, "30") }
            storeForDevice { putString(PREF_DEVICE_SCANNABLE_UNSEEN, "120") }
            storeForDevice { putString("other_key", "value") }
        }

        assertEquals(6, count)
    }

    @Test
    fun autoReconnectChangesEmitForItsKeyOnly() {
        val count = countEmissions(dataSource.autoReconnectChanges(ADDRESS)) {
            storeForDevice { putBoolean(PREF_DEVICE_AUTO_RECONNECT, false) }
            storeForDevice { putBoolean(PREF_DEVICE_CONNECT_BACK, false) }
        }

        assertEquals(1, count)
    }

    private companion object {
        const val ADDRESS = "AA:BB:CC:DD:EE:FF"
        const val OTHER_ADDRESS = "11:22:33:44:55:66"
    }
}
