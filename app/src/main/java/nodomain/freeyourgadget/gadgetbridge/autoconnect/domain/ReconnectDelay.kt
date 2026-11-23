package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

/**
 * What a change in the devices does to the timed reconnect attempts.
 */
sealed interface ReconnectDelay {
    /**
     * Schedule the next attempt in [delayMillis].
     */
    data class Schedule(val delayMillis: Int) : ReconnectDelay

    /**
     * Every device is initialized, so the back-off starts over.
     */
    data object Reset : ReconnectDelay

    data object Unchanged : ReconnectDelay
}
