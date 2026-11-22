package nodomain.freeyourgadget.gadgetbridge.autoconnect.data

import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the sightings in memory: they last until they are cleared or the process ends.
 */
@Singleton
class InMemorySightingRepository @Inject constructor() : SightingRepository {
    private val lastSightings = ConcurrentHashMap<String, Long>()

    override fun getLastSighting(address: String): Long? = lastSightings[address]

    override fun setLastSighting(address: String, millis: Long) {
        lastSightings[address] = millis
    }

    override fun clear() {
        lastSightings.clear()
    }
}
