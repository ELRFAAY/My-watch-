package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice

/**
 * What to do when a scan sees a device.
 */
sealed interface SightingDecision {
    data class Connect(val device: GBDevice) : SightingDecision

    data object Ignore : SightingDecision

    /**
     * Show the beacon as seen, then let its sighting expire after [forMillis].
     */
    data class MarkAsSeen(val device: GBDevice, val forMillis: Long) : SightingDecision
}
