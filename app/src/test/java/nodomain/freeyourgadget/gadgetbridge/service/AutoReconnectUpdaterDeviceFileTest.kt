package nodomain.freeyourgadget.gadgetbridge.service

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_DEVICE_AUTO_RECONNECT
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.DefaultConnectionSettingsRepository
import nodomain.freeyourgadget.gadgetbridge.util.preferences.ScopedPrefsProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AutoReconnectUpdaterDeviceFileTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val scopedPrefs = ScopedPrefsProvider(context)
    private val updater = AutoReconnectUpdater(
        DefaultConnectionSettingsRepository(
            ConnectionSettingsLocalDataSource(
                context.getSharedPreferences("auto_reconnect_updater_test", Context.MODE_PRIVATE),
                scopedPrefs,
            )
        ),
        CoroutineScope(Dispatchers.Main.immediate),
    )
    private val support = mockk<DeviceSupport>(relaxUnitFun = true)

    @Test
    fun aChangeInTheDeviceFileReachesTheSupport() {
        val updates = updater.start(ADDRESS, support)

        scopedPrefs.getDeviceSpecificSharedPrefs(ADDRESS).edit(commit = true) {
            putBoolean(PREF_DEVICE_AUTO_RECONNECT, false)
        }
        updates.cancel()

        verify(exactly = 1) { support.setAutoReconnect(false) }
    }

    private companion object {
        const val ADDRESS = "AA:BB:CC:DD:EE:01"
    }
}
