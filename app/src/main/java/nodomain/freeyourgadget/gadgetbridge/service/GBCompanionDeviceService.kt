/*  Copyright (C) 2025 Thomas Kuehne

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

package nodomain.freeyourgadget.gadgetbridge.service

import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.os.Build
import androidx.annotation.DeprecatedSinceApi
import androidx.annotation.RequiresApi
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.ConnectOnLinkUpUseCase
import nodomain.freeyourgadget.gadgetbridge.di.ApplicationScope
import nodomain.freeyourgadget.gadgetbridge.util.CompanionDeviceUtil
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import javax.inject.Inject

/**
 * Potentially [reconnects][ConnectOnLinkUpUseCase] observed
 * companion devices. Android API documentation:
 * > The system binding CompanionDeviceService elevates the priority of the process that the service
 * > is running in, and thus may prevent the Low-memory killer from killing the process at expense of
 * > other processes with lower priority.
 */
@RequiresApi(Build.VERSION_CODES.S)
@AndroidEntryPoint
class GBCompanionDeviceService : CompanionDeviceService() {
    @Inject
    lateinit var connectOnLinkUp: ConnectOnLinkUpUseCase

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    @Suppress("OVERRIDE_DEPRECATION")
    @DeprecatedSinceApi(api = Build.VERSION_CODES.TIRAMISU)
    override fun onDeviceAppeared(address: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            LOG.debug("observed device {} via onDeviceAppeared(old {})", address, Build.VERSION.SDK_INT)
            observedDevice(address)
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    @DeprecatedSinceApi(api = Build.VERSION_CODES.TIRAMISU)
    override fun onDeviceDisappeared(address: String) {
        // nop - the super is abstract in older versions
    }

    @Suppress("OVERRIDE_DEPRECATION")
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    @DeprecatedSinceApi(api = Build.VERSION_CODES.BAKLAVA)
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            val mac = associationInfo.deviceMacAddress
            if (mac != null) {
                val address = mac.toString()
                LOG.debug("observed device {} via onDeviceAppeared(new {})", address, Build.VERSION.SDK_INT)
                observedDevice(address)
            }
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    @DeprecatedSinceApi(api = Build.VERSION_CODES.BAKLAVA)
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        // nop - the super is abstract in older versions
    }

    @RequiresApi(api = Build.VERSION_CODES.BAKLAVA)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        val code = event.event

        val type = when (code) {
            DevicePresenceEvent.EVENT_BLE_APPEARED -> "EVENT_BLE_APPEARED"
            DevicePresenceEvent.EVENT_BLE_DISAPPEARED -> "EVENT_BLE_DISAPPEARED"
            DevicePresenceEvent.EVENT_BT_CONNECTED -> "EVENT_BT_CONNECTED"
            DevicePresenceEvent.EVENT_BT_DISCONNECTED -> "EVENT_BT_DISCONNECTED"
            DevicePresenceEvent.EVENT_SELF_MANAGED_APPEARED -> "EVENT_SELF_MANAGED_APPEARED"
            DevicePresenceEvent.EVENT_SELF_MANAGED_DISAPPEARED -> "EVENT_SELF_MANAGED_DISAPPEARED"
            else -> code.toString()
        }

        when (code) {
            DevicePresenceEvent.EVENT_BLE_APPEARED,
            DevicePresenceEvent.EVENT_BT_CONNECTED,
            DevicePresenceEvent.EVENT_SELF_MANAGED_APPEARED -> {
                val manager = CompanionDeviceUtil.getCompanionDeviceManager(baseContext)
                if (manager == null) {
                    LOG.error("CompanionDeviceManager is null")
                    return
                }
                for (info in manager.myAssociations) {
                    if (info.id == event.associationId) {
                        val mac = info.deviceMacAddress
                        if (mac != null) {
                            val address = mac.toString()
                            LOG.debug("observed device {} via {}", address, type)
                            observedDevice(address)
                            return
                        }
                    }
                }
                LOG.warn("no matching AssociationInfo for {}", event)
            }

            else -> LOG.debug("onDevicePresenceEvent {} association:{}", type, event.associationId)
        }
    }

    private fun observedDevice(address: String) {
        applicationScope.launch { connectOnLinkUp(address) }
    }

    companion object {
        private val LOG: Logger = LoggerFactory.getLogger(GBCompanionDeviceService::class.java)
    }
}
