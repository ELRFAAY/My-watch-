package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

/**
 * The back-off between timed reconnect attempts.
 *
 * @property delayMillis the delay before the next attempt, [Int.MAX_VALUE] until a device is waiting for reconnect
 * @property backingOff whether the delay is growing with each attempt, rather than following the devices' own delays
 * @property scheduled whether an attempt is scheduled, during which the delay doesn't grow
 */
data class ReconnectBackoff(
    val delayMillis: Int,
    val backingOff: Boolean,
    val scheduled: Boolean,
) {
    companion object {
        val INITIAL = ReconnectBackoff(delayMillis = Int.MAX_VALUE, backingOff = false, scheduled = false)
    }
}
