package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

/**
 * The back-off between timed reconnect attempts.
 */
interface ReconnectBackoffRepository {
    fun getBackoff(): ReconnectBackoff

    fun setBackoff(backoff: ReconnectBackoff)
}
