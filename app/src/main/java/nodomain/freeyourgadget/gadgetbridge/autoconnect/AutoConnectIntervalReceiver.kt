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
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import nodomain.freeyourgadget.gadgetbridge.BuildConfig
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.GetDevicesToReconnectUseCase
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.GetReconnectDelayUseCase
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.ReconnectDelay
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.model.DeviceService
import nodomain.freeyourgadget.gadgetbridge.service.DeviceCommunicationService
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.Calendar

/**
 * Schedules timed reconnect attempts for the devices waiting for reconnect, and makes them when the alarm goes off.
 * [GetReconnectDelayUseCase] and [GetDevicesToReconnectUseCase] decide when and which.
 *
 * @param applicationScope the scope the use cases run on
 */
class AutoConnectIntervalReceiver(
    private val service: DeviceCommunicationService,
    private val getReconnectDelay: GetReconnectDelayUseCase,
    private val getDevicesToReconnect: GetDevicesToReconnectUseCase,
    private val deviceService: DeviceService,
    private val applicationScope: CoroutineScope,
) : BroadcastReceiver() {
    init {
        val filterLocal = IntentFilter()
        filterLocal.addAction(DeviceManager.ACTION_DEVICES_CHANGED)
        LocalBroadcastManager.getInstance(service).registerReceiver(this, filterLocal)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return

        val devices = service.gbDevices.toList()
        if (action == DeviceManager.ACTION_DEVICES_CHANGED) {
            applicationScope.launch {
                val delay = getReconnectDelay(devices)
                if (delay is ReconnectDelay.Schedule) {
                    scheduleReconnect(delay.delayMillis)
                }
            }
        } else if (action == "GB_RECONNECT") {
            applicationScope.launch {
                for (device in getDevicesToReconnect(devices)) {
                    deviceService.forDevice(device).connect()
                }
            }
        }
    }

    private fun scheduleReconnect(delay: Int) {
        LOG.info("scheduling reconnect in {}ms", delay)
        val am = service.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent("GB_RECONNECT")
        intent.setPackage(BuildConfig.APPLICATION_ID)
        val pendingIntent = PendingIntent.getBroadcast(service, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        am.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            Calendar.getInstance().timeInMillis + delay,
            pendingIntent,
        )
    }

    fun destroy() {
        LocalBroadcastManager.getInstance(service).unregisterReceiver(this)
    }

    companion object {
        private val LOG: Logger = LoggerFactory.getLogger(AutoConnectIntervalReceiver::class.java)
    }
}
