package nodomain.freeyourgadget.gadgetbridge.service

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutoReconnectUpdaterTest {
    private val connectionSettings = mockk<ConnectionSettingsRepository>()
    private val support = mockk<DeviceSupport>(relaxUnitFun = true)
    private val changes = MutableSharedFlow<Boolean>()

    private fun stubSetting(current: Boolean) {
        every { connectionSettings.getAutoReconnect(ADDRESS) } returns flow {
            emit(current)
            emitAll(changes)
        }
    }

    @Test
    fun theCurrentValueIsNotPushed() = runTest {
        stubSetting(current = true)
        val updater = AutoReconnectUpdater(connectionSettings, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

        updater.start(ADDRESS, support).cancel()

        verify(exactly = 0) { support.setAutoReconnect(any()) }
    }

    @Test
    fun aChangeReachesTheSupport() = runTest {
        stubSetting(current = true)
        val updater = AutoReconnectUpdater(connectionSettings, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        val updates = updater.start(ADDRESS, support)

        changes.emit(false)
        updates.cancel()

        verify(exactly = 1) { support.setAutoReconnect(false) }
    }

    @Test
    fun noChangeReachesTheSupportOnceStopped() = runTest {
        stubSetting(current = true)
        val updater = AutoReconnectUpdater(connectionSettings, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

        updater.start(ADDRESS, support).cancel()
        changes.emit(false)

        verify(exactly = 0) { support.setAutoReconnect(any()) }
    }

    private companion object {
        const val ADDRESS = "AA:BB:CC:DD:EE:01"
    }
}
