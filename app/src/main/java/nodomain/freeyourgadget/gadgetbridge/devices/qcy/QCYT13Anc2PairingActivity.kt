/*  Copyright (C) 2026 jfq <is73lbtvl@mozmail.com>

    This file is part of Gadgetbridge.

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
package nodomain.freeyourgadget.gadgetbridge.devices.qcy

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity
import nodomain.freeyourgadget.gadgetbridge.activities.pairing.DevicePairingActivity
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceCoordinator
import nodomain.freeyourgadget.gadgetbridge.impl.GBDeviceCandidate
import nodomain.freeyourgadget.gadgetbridge.util.kotlin.getParcelableCompat
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * Pairing of the T13 ANC2: the default pairing screen, followed by the
 * instruction the official QCY app shows once it is connected to the earbuds
 * for the first time.
 *
 * Gadgetbridge only talks to the BLE companion endpoint (`QCY T13 ANC2-APP`).
 * Music and calls are handled by Android over the classic Bluetooth link,
 * which is only set up once the user connects the earbuds - without the
 * `-APP` suffix - in the system Bluetooth settings.
 *
 * This activity is transparent. It runs [DevicePairingActivity] and shows the
 * instruction once that reports a successful pairing.
 */
class QCYT13Anc2PairingActivity : AbstractGBActivity() {
    /**
     * Set once the earbuds are paired and the instruction is still to be
     * confirmed by the user. It is saved across recreations, so the dialog is
     * shown again if the activity was recreated while it was open.
     */
    private var hintPending = false

    private val pairingLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != RESULT_OK) {
            finish()
            return@registerForActivityResult
        }
        hintPending = true
        showAudioHint()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        theme.applyStyle(R.style.ThemeOverlay_App_Translucent, true)

        // Recreated while the default pairing screen is still open or the
        // instruction is being shown: its result arrives on its own.
        if (savedInstanceState != null) {
            hintPending = savedInstanceState.getBoolean(STATE_HINT_PENDING)
            if (hintPending) {
                showAudioHint()
            }
            return
        }

        pairingLauncher.launch(Intent(this, DevicePairingActivity::class.java).putExtras(intent))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_HINT_PENDING, hintPending)
    }

    private fun showAudioHint() {
        val audioName = intent
            .getParcelableCompat<GBDeviceCandidate>(DeviceCoordinator.EXTRA_DEVICE_CANDIDATE)
            ?.name
            ?.removeSuffix(APP_SUFFIX)
            ?.takeIf { it.isNotEmpty() }
            ?: getString(R.string.devicetype_qcy_t13_anc2)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.qcy_pairing_audio_title)
            .setMessage(getString(R.string.qcy_pairing_audio_message, audioName))
            .setPositiveButton(R.string.qcy_pairing_audio_open_settings) { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                } catch (e: ActivityNotFoundException) {
                    LOG.warn("This phone has no Bluetooth settings screen", e)
                }
                finishPairing()
            }
            .setNegativeButton(R.string.qcy_pairing_audio_later) { _, _ -> finishPairing() }
            .setOnCancelListener { finishPairing() }
            .show()
    }

    private fun finishPairing() {
        hintPending = false
        // The discovery screen closes once the pairing activity reports success.
        setResult(RESULT_OK)
        finish()
    }

    companion object {
        private val LOG: Logger = LoggerFactory.getLogger(QCYT13Anc2PairingActivity::class.java)

        private const val STATE_HINT_PENDING = "hint_pending"

        /** Suffix of the BLE companion advertisement; the audio device advertises without it. */
        private const val APP_SUFFIX = "-APP"
    }
}
