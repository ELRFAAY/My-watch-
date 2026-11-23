/*  Copyright (C) 2019-2024 Andreas Shimokawa, Daniel Dakhno, Ganblejs,
    José Rebelo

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

import android.app.AlarmManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import nodomain.freeyourgadget.gadgetbridge.BuildConfig
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.service.DeviceCommunicationService
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.Calendar
import kotlin.math.min

class AutoConnectIntervalReceiver(private val service: DeviceCommunicationService) : BroadcastReceiver() {
    init {
        val filterLocal = IntentFilter()
        filterLocal.addAction(DeviceManager.ACTION_DEVICES_CHANGED)
        LocalBroadcastManager.getInstance(service).registerReceiver(this, filterLocal)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return

        val devices = service.gbDevices
        if (action == DeviceManager.ACTION_DEVICES_CHANGED) {
            var scheduleAutoConnect = false
            var allDevicesInitialized = true
            for (device in devices) {
                if (!device.isInitialized) {
                    allDevicesInitialized = false
                    if (device.state == GBDevice.State.WAITING_FOR_RECONNECT) {
                        scheduleAutoConnect = true
                        // If we are not backing off, find the device with the lowest reconnect delay
                        // to set the value to.
                        if (!mBackingOff) {
                            mDelay = min(mDelay, device.deviceCoordinator.reconnectionDelay)
                        }
                    }
                }
            }

            if (allDevicesInitialized) {
                LOG.info("will reset connection delay, all devices are initialized!")
                mDelay = Int.MAX_VALUE
                mBackingOff = false
                return
            }
            if (scheduleAutoConnect && !mScheduled) {
                scheduleReconnect()
            }
        } else if (action == "GB_RECONNECT") {
            mScheduled = false
            val adapter = BluetoothAdapter.getDefaultAdapter()
            if (adapter == null || !adapter.isEnabled) {
                LOG.info("Bluetooth adapter is disabled - not re-connecting")
                return
            }
            for (device in devices) {
                if (device.state == GBDevice.State.WAITING_FOR_RECONNECT) {
                    LOG.info("time based re-connect to {} ({})", device.address, device.name)
                    GBApplication.deviceService(device).connect()
                }
            }
        }
    }

    private fun scheduleReconnect() {
        scheduleReconnect(mDelay)

        // Exponential backoff with a limit of 64 seconds.
        mBackingOff = true
        mDelay = min(mDelay * 2, 64000)
    }

    private fun scheduleReconnect(delay: Int) {
        LOG.info("scheduling reconnect in {}ms", delay)
        val am = GBApplication.getContext().getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent("GB_RECONNECT")
        intent.setPackage(BuildConfig.APPLICATION_ID)
        val pendingIntent = PendingIntent.getBroadcast(GBApplication.getContext(), 0, intent, PendingIntent.FLAG_IMMUTABLE)
        am.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            Calendar.getInstance().timeInMillis + delay,
            pendingIntent,
        )
        mScheduled = true
    }

    fun destroy() {
        LocalBroadcastManager.getInstance(service).unregisterReceiver(this)
    }

    companion object {
        private val LOG: Logger = LoggerFactory.getLogger(AutoConnectIntervalReceiver::class.java)

        // Delay is in milliseconds
        private var mDelay = Int.MAX_VALUE

        /** don't increase [mDelay] while alarm is already scheduled */
        @Volatile
        private var mScheduled = false

        @Volatile
        private var mBackingOff = false
    }
}
