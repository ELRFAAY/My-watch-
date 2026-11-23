package nodomain.freeyourgadget.gadgetbridge.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository
import nodomain.freeyourgadget.gadgetbridge.di.ApplicationScope
import javax.inject.Inject

/**
 * Keeps a running device support's auto-reconnect in step with the device's setting, so that toggling it reaches
 * the connection straight away.
 */
class AutoReconnectUpdater @Inject constructor(
    private val connectionSettings: ConnectionSettingsRepository,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    /**
     * Pushes every later change of the device's auto-reconnect setting into [support] until the returned job is
     * cancelled. The current value isn't pushed: whoever connects the support sets it.
     */
    fun start(address: String, support: DeviceSupport): Job =
        connectionSettings.getAutoReconnect(address)
            .drop(1)
            .onEach { support.setAutoReconnect(it) }
            .launchIn(applicationScope)
}
