/*  Copyright (C) 2016-2025 Andreas Shimokawa, Daniel Dakhno, José Rebelo, Thomas Kuehne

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
package nodomain.freeyourgadget.gadgetbridge.autoconnect

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.ConnectOnLinkUpUseCase
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * Hands a device's Bluetooth link coming up to [ConnectOnLinkUpUseCase].
 *
 * @param applicationScope the scope the use case runs on
 */
class BluetoothConnectReceiver(
    private val connectOnLinkUp: ConnectOnLinkUpUseCase,
    private val applicationScope: CoroutineScope,
) : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return

        if (action != BluetoothDevice.ACTION_ACL_CONNECTED || !intent.hasExtra(BluetoothDevice.EXTRA_DEVICE)) {
            return
        }

        val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
        if (device == null) {
            LOG.error("Got no device for {}", action)
            return
        }

        val address = device.address
        LOG.debug("observed device {} via ACL_CONNECTED", address)

        applicationScope.launch { connectOnLinkUp(address) }
    }

    companion object {
        private val LOG: Logger = LoggerFactory.getLogger(BluetoothConnectReceiver::class.java)
    }
}
