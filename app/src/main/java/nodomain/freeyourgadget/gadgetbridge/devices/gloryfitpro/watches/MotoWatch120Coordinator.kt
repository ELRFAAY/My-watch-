/*  This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.devices.gloryfitpro.watches

import android.app.Activity
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.devices.gloryfitpro.GloryFitProCoordinator
import nodomain.freeyourgadget.gadgetbridge.devices.gloryfitpro.GloryFitProPairingWarningActivity
import java.util.regex.Pattern

/**
 * Motorola Moto Watch 120 (vendor app: com.ebuynow.motowatchlite).
 * Exposes the GloryFit Pro services (0x55ff cmd 0x35f1/0x35f2, 0x56ff data 0x34f1/0x34f2) and
 * frames packets as 01 | CMD | MODE | ..., matching [GloryFitProCoordinator].
 * Advertised name looks like "Moto Watch 120-XXXX" (last 4 hex digits of the MAC).
 */
class MotoWatch120Coordinator : GloryFitProCoordinator() {
    override fun getManufacturer(): String {
        return "Motorola"
    }

    override fun getSupportedDeviceName(): Pattern? {
        return Pattern.compile("^Moto Watch 120(-[0-9A-F]{4})?$")
    }

    override fun getDeviceNameResource(): Int {
        return R.string.devicetype_moto_watch_120
    }

    // Without the connect handshake the watch disconnects ~30 s after each connect. Any id starting with
    // "motorola" is accepted by a freshly reset watch; one set up with the vendor app resets itself once.
    override fun getPairingId(): String = "motorolagadgetbridge"

    override fun getPairingActivity(): Class<out Activity> = GloryFitProPairingWarningActivity::class.java
}
