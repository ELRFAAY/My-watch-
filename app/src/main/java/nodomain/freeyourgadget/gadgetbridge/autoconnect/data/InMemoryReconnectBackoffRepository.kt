package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the back-off in memory, so it lasts until the process ends, across restarts of the service.
 */
@Singleton
class InMemoryReconnectBackoffRepository @Inject constructor() : ReconnectBackoffRepository {
    @Volatile
    private var backoff = ReconnectBackoff.INITIAL

    override fun getBackoff(): ReconnectBackoff = backoff

    override fun setBackoff(backoff: ReconnectBackoff) {
        this.backoff = backoff
    }
}
