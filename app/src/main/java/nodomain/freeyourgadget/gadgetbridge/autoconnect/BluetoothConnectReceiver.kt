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

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource.Companion.PREF_DEVICE_CONNECT_BY_TRIGGER
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice.State.WAITING_FOR_RECONNECT
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice.State.WAITING_FOR_SCAN
import nodomain.freeyourgadget.gadgetbridge.service.DeviceCommunicationService
import org.slf4j.Logger
import org.slf4j.LoggerFactory

class BluetoothConnectReceiver(@Suppress("UNUSED_PARAMETER") ignored: DeviceCommunicationService) : BroadcastReceiver() {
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

        observedDevice(address)
    }

    companion object {
        private val LOG: Logger = LoggerFactory.getLogger(BluetoothConnectReceiver::class.java)

        private fun connectByTriggerDevice(address: String) {
            for (d in GBApplication.app().deviceManager.devices) {
                val prefs = GBApplication.getDevicePrefs(d)
                val triggerDevice = prefs.getString(PREF_DEVICE_CONNECT_BY_TRIGGER, "none")
                if (triggerDevice == address) {
                    LOG.debug("device {} connect by trigger device: {}", d.aliasOrName, triggerDevice)
                    GBApplication.deviceService(d).connect()
                }
            }
        }

        @JvmStatic
        fun observedDevice(address: String) {
            val manager = GBApplication.app().deviceManager
            val gbDevice = manager.getDeviceByAddress(address)
            connectByTriggerDevice(address)
            if (gbDevice == null) {
                LOG.debug("observed non-GB device {}", address)
                return
            }

            val adapter = BluetoothAdapter.getDefaultAdapter()
            if (adapter == null) {
                LOG.warn("Bluetooth adapter not found - ignoring observed device")
                return
            } else if (!adapter.isEnabled) {
                LOG.warn("Bluetooth adapter is disabled - ignoring observed device")
                return
            }

            val state = gbDevice.state
            if (state == WAITING_FOR_RECONNECT || state == WAITING_FOR_SCAN) {
                LOG.debug("re-connecting to observed device due to state {}", state)
            } else {
                val pref = GBApplication.getDeviceSpecificSharedPrefs(address)
                if (pref.getBoolean(ConnectionSettingsLocalDataSource.PREF_DEVICE_CONNECT_BACK, true)) {
                    LOG.debug("re-connecting to observed device due DEVICE_CONNECT_BACK preference")
                } else {
                    LOG.info("ignoring observed device {} {}", address, state)
                    return
                }
            }

            GBApplication.deviceService(gbDevice).connect()
        }
    }
}
