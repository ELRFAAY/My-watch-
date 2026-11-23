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
package nodomain.freeyourgadget.gadgetbridge.devices.gloryfitpro

import android.content.Intent
import android.os.Bundle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity
import nodomain.freeyourgadget.gadgetbridge.activities.pairing.DevicePairingActivity

/**
 * Shown before pairing a GloryFit Pro watch that needs a pairing id ([GloryFitProCoordinator.getPairingId]):
 * a watch that was set up with its vendor app resets itself (erasing its local data) when it receives a
 * different id. On confirmation this forwards to the default pairing activity with the same extras, and
 * its result goes back to the discovery activity.
 */
class GloryFitProPairingWarningActivity : AbstractGBActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.gloryfitpro_pairing_warning_title)
            .setMessage(R.string.gloryfitpro_pairing_warning_message)
            .setCancelable(false)
            .setPositiveButton(R.string.gloryfitpro_pairing_warning_continue) { _, _ ->
                val forward = Intent(this, DevicePairingActivity::class.java)
                intent.extras?.let { forward.putExtras(it) }
                forward.addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT)
                startActivity(forward)
                finish()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                setResult(RESULT_CANCELED)
                finish()
            }
            .show()
    }
}
