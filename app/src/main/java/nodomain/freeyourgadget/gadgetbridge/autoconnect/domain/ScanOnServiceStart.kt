package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice

/**
 * How the service reconnects devices when it starts.
 *
 * @property reconnectByScan whether devices are reconnected by scanning for them
 * @property devices the devices to wait for a scan to find, empty unless [reconnectByScan]
 */
data class ScanOnServiceStart(
    val reconnectByScan: Boolean,
    val devices: List<GBDevice>,
)
