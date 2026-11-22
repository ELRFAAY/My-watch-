package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultConnectionSettingsRepositoryTest {
    private val dataSource = mockk<ConnectionSettingsLocalDataSource>()
    private val repository = DefaultConnectionSettingsRepository(dataSource)

    private fun stubSettings(autoConnectOnBluetooth: Boolean = true) {
        every { dataSource.getAutoStartOnBoot() } returns false
        every { dataSource.getAutoConnectOnBluetooth() } returns autoConnectOnBluetooth
        every { dataSource.getReconnectOnlyToConnected() } returns false
        every { dataSource.getReconnectByScan() } returns true
        every { dataSource.getLastDeviceAddresses() } returns setOf(ADDRESS)
        every { dataSource.getLastRestartReconnect() } returns 1234L
    }

    private fun stubDeviceSettings() {
        every { dataSource.getAutoReconnect(ADDRESS) } returns false
        every { dataSource.getConnectBack(ADDRESS) } returns true
        every { dataSource.getConnectByTrigger(ADDRESS) } returns OTHER_ADDRESS
        every { dataSource.getScannableRssiThreshold(ADDRESS) } returns -70
        every { dataSource.getScannableDebounceSeconds(ADDRESS) } returns 30L
        every { dataSource.getScannableUnseenSeconds(ADDRESS) } returns 120L
    }

    @Test
    fun settingsAreReadFromTheDataSource() = runTest {
        stubSettings()
        every { dataSource.settingsChanges() } returns MutableSharedFlow()

        assertEquals(
            ConnectionSettings(
                autoStartOnBoot = false,
                autoConnectOnBluetooth = true,
                reconnectOnlyToConnected = false,
                reconnectByScan = true,
                lastDeviceAddresses = setOf(ADDRESS),
                lastRestartReconnectMillis = 1234L,
            ),
            repository.settings.first(),
        )
    }

    @Test
    fun deviceSettingsAreReadFromTheDataSource() = runTest {
        stubDeviceSettings()
        every { dataSource.deviceSettingsChanges(ADDRESS) } returns MutableSharedFlow()

        assertEquals(
            DeviceConnectionSettings(
                autoReconnect = false,
                connectBack = true,
                connectByTriggerAddress = OTHER_ADDRESS,
                scannableRssiThreshold = -70,
                scannableDebounceSeconds = 30L,
                scannableUnseenSeconds = 120L,
            ),
            repository.getDeviceSettings(ADDRESS).first(),
        )
    }

    @Test
    fun firstReturnsInTheCallersFrame() {
        stubSettings()
        stubDeviceSettings()
        every { dataSource.settingsChanges() } returns MutableSharedFlow()
        every { dataSource.deviceSettingsChanges(ADDRESS) } returns MutableSharedFlow()
        every { dataSource.autoReconnectChanges(ADDRESS) } returns MutableSharedFlow()
        val scope = CoroutineScope(Dispatchers.Unconfined)

        val reads = listOf(
            scope.launch { repository.settings.first() },
            scope.launch { repository.getDeviceSettings(ADDRESS).first() },
            scope.launch { repository.getAutoReconnect(ADDRESS).first() },
        )

        assertTrue(reads.all { it.isCompleted })
    }

    @Test
    fun settingsEmitAgainOnEachChange() = runTest {
        stubSettings(autoConnectOnBluetooth = false)
        val changes = MutableSharedFlow<Unit>()
        every { dataSource.settingsChanges() } returns changes
        val seen = mutableListOf<Boolean>()
        val collection = repository.settings
            .onEach { seen += it.autoConnectOnBluetooth }
            .launchIn(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

        stubSettings(autoConnectOnBluetooth = true)
        changes.emit(Unit)
        collection.cancel()

        assertEquals(listOf(false, true), seen)
    }

    @Test
    fun deviceSettingsEmitAgainOnEachChange() = runTest {
        stubDeviceSettings()
        val changes = MutableSharedFlow<Unit>()
        every { dataSource.deviceSettingsChanges(ADDRESS) } returns changes
        val seen = mutableListOf<Int>()
        val collection = repository.getDeviceSettings(ADDRESS)
            .onEach { seen += it.scannableRssiThreshold }
            .launchIn(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

        every { dataSource.getScannableRssiThreshold(ADDRESS) } returns -50
        changes.emit(Unit)
        collection.cancel()

        assertEquals(listOf(-70, -50), seen)
    }

    @Test
    fun autoReconnectEmitsAgainOnEachChange() = runTest {
        every { dataSource.getAutoReconnect(ADDRESS) } returns true
        val changes = MutableSharedFlow<Unit>()
        every { dataSource.autoReconnectChanges(ADDRESS) } returns changes
        val seen = mutableListOf<Boolean>()
        val collection = repository.getAutoReconnect(ADDRESS)
            .onEach { seen += it }
            .launchIn(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

        every { dataSource.getAutoReconnect(ADDRESS) } returns false
        changes.emit(Unit)
        collection.cancel()

        assertEquals(listOf(true, false), seen)
    }

    @Test
    fun editsGoToTheDataSource() = runTest {
        every { dataSource.addLastDeviceAddress(ADDRESS) } returns Unit
        every { dataSource.setLastRestartReconnect(5678L) } returns Unit

        repository.addLastDeviceAddress(ADDRESS)
        repository.setLastRestartReconnect(5678L)

        verify { dataSource.addLastDeviceAddress(ADDRESS) }
        verify { dataSource.setLastRestartReconnect(5678L) }
    }

    private companion object {
        const val ADDRESS = "AA:BB:CC:DD:EE:FF"
        const val OTHER_ADDRESS = "11:22:33:44:55:66"
    }
}
