package nodomain.freeyourgadget.gadgetbridge.autoconnect.domain

import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.SightingRepository
import java.time.Clock
import javax.inject.Inject

/**
 * Ends a beacon's sighting: its unseen time counts from now.
 */
class ExpireSightingUseCase @Inject constructor(
    private val sightings: SightingRepository,
    private val clock: Clock,
) {
    suspend operator fun invoke(address: String) {
        sightings.setLastSighting(address, clock.millis())
    }
}
