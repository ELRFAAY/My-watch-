package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

/**
 * When each beacon was last seen by a scan, in epoch milliseconds.
 */
interface SightingRepository {
    /**
     * The device's last sighting, or null if it hasn't been seen since the sightings were last cleared.
     */
    fun getLastSighting(address: String): Long?

    fun setLastSighting(address: String, millis: Long)

    fun clear()
}
