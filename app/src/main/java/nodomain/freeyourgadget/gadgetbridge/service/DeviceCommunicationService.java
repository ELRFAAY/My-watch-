/*  Copyright (C) 2015-2026 Andreas Böhler, Andreas Shimokawa, Arjan
    Schrijver, Avamander, Carsten Pfeiffer, Daniel Dakhno, Daniele Gobbetti,
    Daniel Hauck, Davis Mosenkovs, Dikay900, Dmitriy Bogdanov, Frank Slezak,
    Gabriele Monaco, Gordon Williams, ivanovlev, João Paulo Barraca, José
    Rebelo, Julien Pivotto, Kasha, keeshii, Martin, Martin Braun, Matthieu
    Baerts, mvn23, NekoBox, Nephiel, Petr Vaněk, Sebastian Kranz, Sergey
    Trofimov, Steffen Liebergeld, Taavi Eomäe, TylerWilliamson, Uwe Hermann,
    Yoran Vulker, Thomas Kuehne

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
package nodomain.freeyourgadget.gadgetbridge.service;

import static nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_DEVICE_STRESS_TEST_CONNECT_COUNT;
import static nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_DEVICE_STRESS_TEST_CONNECT_PARALLEL;
import static nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_DEVICE_STRESS_TEST_DISPOSE;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.ACTION_CONNECT;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.ACTION_DELETE_NOTIFICATION;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.ACTION_DISCONNECT;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.ACTION_NOTIFICATION;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.ACTION_SLEEP_AS_ANDROID;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.EXTRA_SLEEP_AS_ANDROID_ACTION;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.EXTRA_CONNECT_FIRST_TIME;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.EXTRA_NOTIFICATION_ID;

import android.Manifest;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;

import javax.inject.Inject;

import dagger.hilt.android.AndroidEntryPoint;
import kotlin.Unit;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.flow.FlowKt;

import nodomain.freeyourgadget.gadgetbridge.BuildConfig;
import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.GBException;
import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.activities.HeartRateUtils;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.AutoConnectIntervalReceiver;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.BluetoothConnectReceiver;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsLocalDataSource;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.data.ConnectionSettingsRepository;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.ConnectOnLinkUpUseCase;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.EvaluateSightingUseCase;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.ExpireSightingUseCase;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.GetDevicesToConnectUseCase;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.GetDevicesToReconnectAfterRestartUseCase;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.GetDevicesToReconnectUseCase;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.GetDevicesToScanOnServiceStartUseCase;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.GetReconnectDelayUseCase;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.ScanOnServiceStart;
import nodomain.freeyourgadget.gadgetbridge.autoconnect.domain.SightingDecision;
import nodomain.freeyourgadget.gadgetbridge.capabilities.loyaltycards.CatimaManager;
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceCoordinator;
import nodomain.freeyourgadget.gadgetbridge.di.ApplicationScope;
import nodomain.freeyourgadget.gadgetbridge.externalevents.CalendarReceiver;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.model.DeviceService;
import nodomain.freeyourgadget.gadgetbridge.service.btle.BLEScanService;
import nodomain.freeyourgadget.gadgetbridge.util.GB;
import nodomain.freeyourgadget.gadgetbridge.util.GBPrefs;
import nodomain.freeyourgadget.gadgetbridge.util.coroutines.JavaCoroutines;
import nodomain.freeyourgadget.gadgetbridge.util.permissions.GBPermission;

@AndroidEntryPoint
public class DeviceCommunicationService extends Service implements SharedPreferences.OnSharedPreferenceChangeListener {
    public static class DeviceStruct {
        private GBDevice device;
        private DeviceCoordinator coordinator;
        private DeviceSupport deviceSupport;

        public GBDevice getDevice() {
            return device;
        }

        public void setDevice(GBDevice device) {
            this.device = device;
        }

        public DeviceCoordinator getCoordinator() {
            return coordinator;
        }

        public void setCoordinator(DeviceCoordinator coordinator) {
            this.coordinator = coordinator;
        }

        public DeviceSupport getDeviceSupport() {
            return deviceSupport;
        }

        public void setDeviceSupport(DeviceSupport deviceSupport) {
            this.deviceSupport = deviceSupport;
        }
    }

    public static class DeviceNotFoundException extends GBException {
        private final String address;

        public DeviceNotFoundException(GBDevice device) {
            this.address = device.getAddress();
        }

        public DeviceNotFoundException(String address) {
            this.address = address;
        }

        @Nullable
        @Override
        public String getMessage() {
            return String.format("device %s not found cached", address);
        }
    }

    private static final Logger LOG = LoggerFactory.getLogger(DeviceCommunicationService.class);

    @Inject
    @ApplicationScope
    CoroutineScope applicationScope;

    @Inject
    ConnectionSettingsRepository connectionSettings;

    @Inject
    GetDevicesToReconnectAfterRestartUseCase getDevicesToReconnectAfterRestart;

    @Inject
    GetDevicesToConnectUseCase getDevicesToConnect;

    @Inject
    GetDevicesToScanOnServiceStartUseCase getDevicesToScanOnServiceStart;

    @Inject
    EvaluateSightingUseCase evaluateSighting;

    @Inject
    ExpireSightingUseCase expireSighting;

    @Inject
    ConnectOnLinkUpUseCase connectOnLinkUp;

    @Inject
    GetReconnectDelayUseCase getReconnectDelay;

    @Inject
    GetDevicesToReconnectUseCase getDevicesToReconnect;

    @Inject
    DeviceService deviceService;

    @Inject
    AutoReconnectUpdater autoReconnectUpdater;

    private DeviceSupportFactory mFactory;
    private final ArrayList<DeviceStruct> deviceStructs = new ArrayList<>(1);
    private final HashMap<DeviceStruct, Job> autoReconnectUpdates = new HashMap<>();
    private final HashMap<String, ArrayList<Intent>> cachedNotifications = new HashMap<>();
    private DeviceReceiversManager deviceReceiversManager;

    private BluetoothConnectReceiver mBlueToothConnectReceiver = null;
    private AutoConnectIntervalReceiver mAutoConnectIntervalReceiver = null;

    private final int NOTIFICATIONS_CACHE_MAX = 10;  // maximum amount of notifications to cache per device while disconnected

    private final PendingSleepAsAndroidAction pendingSleepAsAndroidAction = new PendingSleepAsAndroidAction();
    private boolean allowBluetoothIntentApi = false;
    private boolean reconnectViaScan = ConnectionSettingsLocalDataSource.DEFAULT_RECONNECT_BY_SCAN;
    private boolean previousProcessFailed = false;

    private final String API_LEGACY_COMMAND_BLUETOOTH_CONNECT = "nodomain.freeyourgadget.gadgetbridge.BLUETOOTH_CONNECT";
    private final String API_LEGACY_COMMAND_BLUETOOTH_DISCONNECT = "nodomain.freeyourgadget.gadgetbridge.BLUETOOTH_DISCONNECT";
    private final String API_LEGACY_ACTION_DEVICE_CONNECTED = "nodomain.freeyourgadget.gadgetbridge.BLUETOOTH_CONNECTED";
    private final String API_LEGACY_ACTION_DEVICE_SCANNED = "nodomain.freeyourgadget.gadgetbridge.BLUETOOTH_SCANNED";

    private void sendDeviceAPIBroadcast(String address, String action) {
        if (!allowBluetoothIntentApi) {
            LOG.debug("not sending API event due to settings");
            return;
        }
        Intent intent = new Intent(action);
        intent.putExtra("EXTRA_DEVICE_ADDRESS", address);

        sendBroadcast(intent);
    }

    private void sendDeviceConnectedBroadcast(String address) {
        sendDeviceAPIBroadcast(address, API_LEGACY_ACTION_DEVICE_CONNECTED);
    }

    BroadcastReceiver bluetoothCommandReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!allowBluetoothIntentApi) {
                LOG.error("Connection API not allowed in settings");
                return;
            }
            Bundle extras = intent.getExtras();
            if (extras == null) {
                LOG.error("no extras provided in Intent");
                return;
            }
            final String action = intent.getAction();
            if (action == null) {
                LOG.error("Action for bluetooth command is null");
                return;
            }
            String address = extras.getString("EXTRA_DEVICE_ADDRESS", "");
            if (address.isEmpty()) {
                LOG.error("no bluetooth address provided in Intent");
                return;
            }
            GBDevice targetDevice = GBApplication.app()
                    .getDeviceManager()
                    .getDeviceByAddress(address);

            if (targetDevice == null) {
                LOG.error("device {} not registered", address);
                return;
            }

            switch (action) {
                case API_LEGACY_COMMAND_BLUETOOTH_CONNECT:
                    if (isDeviceConnected(address)) {
                        LOG.info("device {} already connected", address);
                        sendDeviceConnectedBroadcast(address);

                        return;
                    }

                    LOG.info("connecting to {}", address);

                    GBApplication.deviceService(targetDevice).connect();
                    break;
                case API_LEGACY_COMMAND_BLUETOOTH_DISCONNECT:
                    LOG.info("disconnecting from {}", address);

                    GBApplication.deviceService(targetDevice).disconnect();
                    break;
            }
        }
    };

    public static boolean isRunning(final Context context) {
        final ActivityManager manager = (ActivityManager) context.getSystemService(ACTIVITY_SERVICE);
        if (manager == null) {
            return false;
        }
        for (ActivityManager.RunningServiceInfo service : manager.getRunningServices(Integer.MAX_VALUE)) {
            if (DeviceCommunicationService.class.getName().equals(service.service.getClassName())) {
                return true;
            }
        }
        return false;
    }

    public DeviceCommunicationService() {

    }

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (GBDevice.ACTION_DEVICE_CHANGED.equals(action)) {
                final GBDevice device = intent.getParcelableExtra(GBDevice.EXTRA_DEVICE);
                if (device == null) {
                    // Should never happen
                    LOG.error("Got ACTION_DEVICE_CHANGED without device");
                    return;
                }

                // create a new instance of the changed devices coordinator, in case it's capabilities changed
                DeviceStruct cachedStruct = getDeviceStructOrNull(device);
                if (cachedStruct != null) {
                    cachedStruct.setDevice(device);
                    DeviceCoordinator newCoordinator = device.getDeviceCoordinator();
                    cachedStruct.setCoordinator(newCoordinator);
                } else {
                    LOG.trace("Got null struct for changed device {}", device);
                }
                updateReceiversState();

                GBDevice.DeviceUpdateSubject subject = (GBDevice.DeviceUpdateSubject) intent.getSerializableExtra(GBDevice.EXTRA_UPDATE_SUBJECT);

                if (subject == GBDevice.DeviceUpdateSubject.DEVICE_STATE && device.isInitialized()) {
                    //Store the time the device was initialized for optional sorting in Control Center
                    GBApplication.getDeviceSpecificSharedPrefs(device.getAddress())
                            .edit()
                            .putLong(GBPrefs.LAST_CONNECTED_TS, System.currentTimeMillis())
                            .apply();
                    sendDeviceConnectedBroadcast(device.getAddress());
                    sendCachedNotifications(device);
                    sendPendingSleepAsAndroidAction(device);
                    new CatimaManager(DeviceCommunicationService.this).autoSync(device);
                } else if (subject == GBDevice.DeviceUpdateSubject.DEVICE_STATE && (device.getState() == GBDevice.State.SCANNED)) {
                    sendDeviceAPIBroadcast(device.getAddress(), API_LEGACY_ACTION_DEVICE_SCANNED);
                }
            } else if (CatimaManager.ACTION_LOYALTY_CARDS_REFRESH_OBSERVER.equals(action)) {
                deviceReceiversManager.refreshCatimaContentObserver();
            } else if (GBPermission.ACTION_PERMISSIONS_GRANTED.equals(action)) {
                final List<String> permissions = intent.getStringArrayListExtra(GBPermission.EXTRA_PERMISSIONS);
                if (permissions != null) {
                    onPermissionsGranted(permissions);
                }
            } else if (BLEScanService.EVENT_DEVICE_FOUND.equals(action)) {
                final String deviceAddress = intent.getStringExtra(BLEScanService.EXTRA_DEVICE_ADDRESS);
                final int actualRSSI = intent.getIntExtra(BLEScanService.EXTRA_RSSI, 0);
                JavaCoroutines.launch(applicationScope, c -> evaluateSighting.invoke(deviceAddress, actualRSSI, c), DeviceCommunicationService.this::onSighting);
            }
        }
    };

    private void onSighting(final SightingDecision decision) {
        if (decision instanceof SightingDecision.Connect connect) {
            connectToDevice(connect.getDevice(), false);
        } else if (decision instanceof SightingDecision.MarkAsSeen markAsSeen) {
            final GBDevice target = markAsSeen.getDevice();
            target.setUpdateState(GBDevice.State.SCANNED, this);
            new Handler().postDelayed(() -> {
                if (target.getState() != GBDevice.State.SCANNED) {
                    return;
                }
                JavaCoroutines.<Unit>launch(applicationScope, c -> expireSighting.invoke(target.getAddress(), c),
                        unit -> target.setUpdateState(GBDevice.State.WAITING_FOR_SCAN, this));
            }, markAsSeen.getForMillis());
        }
    }

    private void onPermissionsGranted(final List<String> permissions) {
        LOG.info("Permissions granted: {}", permissions);
        // Some permissions are checked when registering the receivers
        updateReceiversState();
        if (permissions.contains(GBPermission.GADGETBRIDGE_NOTIFICATIONS.name())) {
            // Show the service notification right away
            GB.updateNotification(GBApplication.app().getDeviceManager().getSelectedDevices(), this);
        }
        if (permissions.contains(GBPermission.BLUETOOTH.name())) {
            // Without the Bluetooth permission, the service did not start in the foreground
            startForeground();
        }
    }

    private void updateReceiversState() {
        boolean enableReceivers = false;
        boolean anyDeviceInitialized = false;
        List<GBDevice> devicesWithCalendar = new ArrayList<>();

        DeviceReceiversManager.FeatureSet features = new DeviceReceiversManager.FeatureSet();

        for (DeviceStruct struct : deviceStructs) {
            final GBDevice device = struct.getDevice();
            DeviceSupport deviceSupport = struct.getDeviceSupport();
            if ((deviceSupport != null && deviceSupport.useAutoConnect()) || isDeviceInitialized(device)) {
                enableReceivers = true;
            }
            if (isDeviceInitialized(device)) {
                anyDeviceInitialized = true;
            }

            DeviceCoordinator coordinator = struct.getCoordinator();
            if (coordinator != null) {
                features.logicalOr(coordinator, device);
                if (coordinator.supportsCalendarEvents(device)) {
                    devicesWithCalendar.add(device);
                }
            }
        }
        deviceReceiversManager.setReceiversEnableState(enableReceivers, anyDeviceInitialized, features, devicesWithCalendar);
    }

    private void registerInternalReceivers() {
        IntentFilter localFilter = new IntentFilter();
        localFilter.addAction(GBDevice.ACTION_DEVICE_CHANGED);
        localFilter.addAction(BLEScanService.EVENT_DEVICE_FOUND);
        localFilter.addAction(CatimaManager.ACTION_LOYALTY_CARDS_REFRESH_OBSERVER);
        localFilter.addAction(GBPermission.ACTION_PERMISSIONS_GRANTED);
        //noinspection deprecation
        LocalBroadcastManager.getInstance(this).registerReceiver(mReceiver, localFilter);
    }

    private void registerExternalReceivers() {
        mBlueToothConnectReceiver = new BluetoothConnectReceiver(connectOnLinkUp, applicationScope);
        ContextCompat.registerReceiver(this, mBlueToothConnectReceiver, new IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED), ContextCompat.RECEIVER_EXPORTED);

        mAutoConnectIntervalReceiver = new AutoConnectIntervalReceiver(this, getReconnectDelay, getDevicesToReconnect, deviceService, applicationScope);
        ContextCompat.registerReceiver(this, mAutoConnectIntervalReceiver, new IntentFilter("GB_RECONNECT"), ContextCompat.RECEIVER_EXPORTED);

        IntentFilter bluetoothCommandFilter = new IntentFilter();
        bluetoothCommandFilter.addAction(API_LEGACY_COMMAND_BLUETOOTH_CONNECT);
        bluetoothCommandFilter.addAction(API_LEGACY_COMMAND_BLUETOOTH_DISCONNECT);
        ContextCompat.registerReceiver(this, bluetoothCommandReceiver, bluetoothCommandFilter, ContextCompat.RECEIVER_EXPORTED);

        deviceReceiversManager.registerReceivers();
    }

    @Override
    public void onCreate() {
        LOG.debug("DeviceCommunicationService is being created");
        super.onCreate();
        logLastExitReason();
        mFactory = new DeviceSupportFactory(this);
        deviceReceiversManager = new DeviceReceiversManager(this);

        registerInternalReceivers();
        registerExternalReceivers();

        if (hasPrefs()) {
            getPrefs().getPreferences().registerOnSharedPreferenceChangeListener(this);
            allowBluetoothIntentApi = getPrefs().getBoolean(GBPrefs.PREF_ALLOW_INTENT_API, false);
        }

        startForeground();
        updateReceiversState();
        JavaCoroutines.launch(applicationScope, getDevicesToScanOnServiceStart::invoke, this::scanForDevices);
    }

    /**
     * A process killed by the system writes nothing to the log, so record why the previous one
     * ended.
     */
    private void logLastExitReason() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return;
        }
        final ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (am == null) {
            return;
        }
        try {
            final List<ApplicationExitInfo> exits = am.getHistoricalProcessExitReasons(getPackageName(), 0, 1);
            if (!exits.isEmpty()) {
                final ApplicationExitInfo exit = exits.get(0);
                LOG.info("Previous process exit: reason={} status={} importance={} at {} ({})",
                        exit.getReason(), exit.getStatus(), exit.getImportance(),
                        new Date(exit.getTimestamp()), exit.getDescription());
                previousProcessFailed = switch (exit.getReason()) {
                    case ApplicationExitInfo.REASON_CRASH,
                         ApplicationExitInfo.REASON_CRASH_NATIVE,
                         ApplicationExitInfo.REASON_ANR -> true;
                    default -> false;
                };
            }
        } catch (final Exception e) {
            LOG.warn("Failed to read the previous process exit reason", e);
        }
    }

    private void reconnectAfterRestart() {
        if (!hasPrefs()) {
            LOG.warn("Not reconnecting after restart, no prefs");
            return;
        }
        JavaCoroutines.<List<? extends GBDevice>>launch(applicationScope, c -> getDevicesToReconnectAfterRestart.invoke(
                previousProcessFailed,
                device -> getDeviceStructOrNull(device) != null,
                c
        ), devices -> {
            for (final GBDevice device : devices) {
                connectToDevice(device, false);
            }
        });
    }

    private void scanForDevices(final ScanOnServiceStart scan) {
        reconnectViaScan = scan.getReconnectByScan();
        if (!reconnectViaScan) {
            return;
        }
        for (final GBDevice device : scan.getDevices()) {
            createDeviceStruct(device);
            device.setUpdateState(GBDevice.State.WAITING_FOR_SCAN, this);
        }

        Intent scanServiceIntent = new Intent(this, BLEScanService.class);
        startService(scanServiceIntent);
    }

    private DeviceStruct createDeviceStruct(GBDevice target) {
        DeviceStruct registeredStruct = new DeviceStruct();
        registeredStruct.setDevice(target);
        registeredStruct.setCoordinator(target.getDeviceCoordinator());
        deviceStructs.add(registeredStruct);
        return registeredStruct;
    }

    private void connectToDevice(@Nullable final GBDevice device, final boolean firstTime) {
        if (device != null) {
            connectToDevices(Collections.singletonList(device), true, firstTime);
            return;
        }
        JavaCoroutines.launch(applicationScope, getDevicesToConnect::invoke, devices -> connectToDevices(devices, false, firstTime));
    }

    /**
     * @param fromExtra whether the connect named the devices, rather than leaving them to the auto-connect rules
     */
    private void connectToDevices(final List<? extends GBDevice> gbDevs, final boolean fromExtra, final boolean firstTime) {
        if (gbDevs.isEmpty()) {
            LOG.warn("No devices to connect to");
            return;
        }

        for (final GBDevice gbDevice : gbDevs) {
            JavaCoroutines.<Boolean>launch(applicationScope, c -> FlowKt.first(connectionSettings.getAutoReconnect(gbDevice.getAddress()), c), storedAutoReconnect -> connectToDevice(gbDevice, storedAutoReconnect, fromExtra, firstTime));
        }
    }

    private void connectToDevice(final GBDevice gbDevice, final boolean storedAutoReconnect, final boolean fromExtra, final boolean firstTime) {
        final GBPrefs prefs = getPrefs();
        final String deviceAddress = gbDevice.getAddress();

        LOG.debug("Will attempt to connect to {}", gbDevice);
        final GBDevice.State stateBeforeConnect = gbDevice.getState();
        final boolean automaticReconnect = stateBeforeConnect == GBDevice.State.WAITING_FOR_RECONNECT ||
                stateBeforeConnect == GBDevice.State.WAITING_FOR_SCAN;

        if (!gbDevice.getDeviceCoordinator().isConnectable()) {
            // we cannot connect to beacons, skip this device
            LOG.debug("connectToDevice - {} isn't connectable", deviceAddress);
            if (fromExtra) {
                GB.toast("Cannot connect to Scannable Device", Toast.LENGTH_SHORT, GB.INFO);
            }
            return;
        }

        if (prefs != null && prefs.getPreferences() != null) {
            JavaCoroutines.<Unit>launch(applicationScope, c -> connectionSettings.addLastDeviceAddress(deviceAddress, c),
                    unit -> connectDeviceSupport(gbDevice, storedAutoReconnect, fromExtra, firstTime, automaticReconnect));
        } else {
            connectDeviceSupport(gbDevice, ConnectionSettingsLocalDataSource.DEFAULT_AUTO_RECONNECT, fromExtra, firstTime, automaticReconnect);
        }
    }

    private void connectDeviceSupport(final GBDevice gbDevice, final boolean autoReconnect, final boolean fromExtra, final boolean firstTime, final boolean automaticReconnect) {
        final String deviceAddress = gbDevice.getAddress();
        if (!fromExtra && !autoReconnect) {
            LOG.debug("connectToDevice - {} neither from extra nor auto reconnect (2)",
                    deviceAddress);
            return;
        }

        final DeviceCoordinator.ConnectionType connectionType = gbDevice.getDeviceCoordinator().getConnectionType();
        if ((connectionType.usesBluetoothLE() || connectionType.usesBluetoothClassic()) && !GBPermission.BLUETOOTH.isGranted(this)) {
            LOG.warn("connectToDevice - {} skipped, Bluetooth permission not granted", deviceAddress);
            return;
        }

        DeviceStruct registeredStruct = getDeviceStructOrNull(gbDevice);
        if (registeredStruct == null) {
            LOG.debug("connectToDevice - {} create new device struct", deviceAddress);
            registeredStruct = createDeviceStruct(gbDevice);
        }

        try {
            DeviceSupport deviceSupport = registeredStruct.getDeviceSupport();

            if (deviceSupport != null) {
                if (deviceSupport.isConnected()) {
                    LOG.debug("connectToDevice - {} device support is already connected",
                            deviceAddress);
                    return;
                }

                if (deviceSupport.isConnecting()) {
                    LOG.debug("connectToDevice - {} device support is already isConnecting",
                            deviceAddress);
                    return;
                }
            }

            if (deviceSupport != null && !deviceSupport.canReconnect()) {
                try {
                    LOG.debug("connectToDevice - {} dispose device support", deviceAddress);
                    if (BuildConfig.DEBUG) {
                        stressTestDispose(deviceSupport);
                    } else {
                        deviceSupport.dispose();
                    }
                } catch (final Exception e) {
                    LOG.error("connectToDevice - {} failed to dispose device support",
                            deviceAddress, e);
                }
                deviceSupport = null;
            }

            final boolean createSupport = (deviceSupport == null);
            if (createSupport) {
                LOG.debug("connectToDevice - create new device support for {} ({})", deviceAddress, gbDevice.getType());
                deviceSupport = mFactory.createDeviceSupport(gbDevice);
                LOG.debug("connectToDevice - created {} for {}", deviceSupport != null ? deviceSupport.getClass().getSimpleName() : "(null)", deviceAddress);
                // The struct might still contain the device from the previous support, which stays NOT_CONNECTED
                registeredStruct.setDevice(gbDevice);
                setDeviceSupport(registeredStruct, deviceSupport);
            }

            if (deviceSupport != null) {
                try {
                    final boolean connected;
                    if (firstTime) {
                        connected = deviceSupport.connectFirstTime();
                    } else {
                        deviceSupport.setAutoReconnect(autoReconnect);
                        deviceSupport.setScanReconnect(reconnectViaScan);
                        if (BuildConfig.DEBUG) {
                            connected = stressTestConnect(deviceSupport);
                        } else {
                            connected = deviceSupport.connect();
                        }
                    }
                    LOG.debug("connectToDevice - {} connected:{} firstTime:{}", deviceAddress,
                            connected, firstTime);
                } catch (Exception e) {
                    try {
                        deviceSupport.dispose();
                    } catch (Exception ignored) {
                    }
                    setDeviceSupport(registeredStruct, null);
                    throw e;
                }
            } else {
                // no device found, check transport availability and warn
                final BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
                if (adapter == null) {
                    GB.toast(this, getString(R.string.bluetooth_is_not_supported_), Toast.LENGTH_SHORT, GB.WARN);
                } else if (!adapter.isEnabled() && automaticReconnect) {
                    LOG.warn("connectToDevice - {} Bluetooth is disabled", deviceAddress);
                } else if (!adapter.isEnabled()) {
                    GB.toast(this, getString(R.string.bluetooth_is_disabled_), Toast.LENGTH_SHORT, GB.WARN);
                } else {
                    GB.toast(this, getString(R.string.cannot_connect, "Can't create device support"), Toast.LENGTH_SHORT, GB.ERROR);
                }
            }
        } catch (Exception e) {
            LOG.warn("exception in connectToDevice for {}", deviceAddress, e);
            GB.toast(this, getString(R.string.cannot_connect, e.getLocalizedMessage()), Toast.LENGTH_SHORT, GB.ERROR, e);
        }

        registeredStruct.getDevice().sendDeviceUpdateIntent(this);
    }

    @Override
    public synchronized int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            LOG.info("no intent");
            reconnectAfterRestart();
            return START_STICKY;
        }

        String action = intent.getAction();

        if (action == null) {
            LOG.info("no action");
            return START_STICKY;
        }

        // when we get past this, we should have valid mDeviceSupport and mGBDevice instances

        GBDevice targetDevice = intent.getParcelableExtra(GBDevice.EXTRA_DEVICE);

        LOG.debug("Service startcommand: {}{}", action, targetDevice != null ? " (" + targetDevice.getAddress() + ")" : "");

        switch (action) {
            case ACTION_CONNECT:
                boolean firstTime = intent.getBooleanExtra(EXTRA_CONNECT_FIRST_TIME, false);
                connectToDevice(targetDevice, firstTime);
                break;
            default:
                ArrayList<GBDevice> targetedDevices = new ArrayList<>();
                if (targetDevice != null) {
                    targetedDevices.add(targetDevice);
                } else if (ACTION_SLEEP_AS_ANDROID.equals(action)) {
                    final GBDevice saaDevice = getSleepAsAndroidDevice();
                    if (saaDevice == null) {
                        LOG.debug("No device configured for Sleep as Android, dropping {}", action);
                    } else if (hasLiveLink(saaDevice)) {
                        targetedDevices.add(saaDevice);
                    } else {
                        connectForSleepAsAndroid(intent, saaDevice);
                    }
                } else {
                    for (GBDevice device : getGBDevices()) {
                        if (isDeviceInitialized(device)) {
                            targetedDevices.add(device);
                        } else if (isDeviceReconnecting(device) && action.equals(ACTION_NOTIFICATION) && GBApplication.getPrefs().getBoolean("notification_cache_while_disconnected", false)) {
                            if (!cachedNotifications.containsKey(device.getAddress())) {
                                cachedNotifications.put(device.getAddress(), new ArrayList<>());
                            }
                            ArrayList<Intent> notifCache = cachedNotifications.get(device.getAddress());
                            notifCache.add(intent);
                            if (notifCache.size() > NOTIFICATIONS_CACHE_MAX) {
                                // remove the oldest notification if the maximum is reached
                                notifCache.remove(0);
                            }
                        } else if (action.equals(ACTION_DELETE_NOTIFICATION)) {
                            ArrayList<Intent> notifCache = cachedNotifications.get(device.getAddress());
                            if (notifCache != null) {
                                int notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1);
                                ArrayList<Intent> toRemove = new ArrayList<>();
                                for (Intent cached : notifCache) {
                                    if (notifId == cached.getIntExtra(EXTRA_NOTIFICATION_ID, -1)) {
                                        toRemove.add(cached);
                                    }
                                }
                                notifCache.removeAll(toRemove);
                            }
                        } else if (action.equals(ACTION_DISCONNECT) && device.getState() != GBDevice.State.NOT_CONNECTED) {
                            targetedDevices.add(device);
                        }
                    }
                }
                for (GBDevice device1 : targetedDevices) {
                    try {
                        handleAction(intent, action, device1);
                    } catch (DeviceNotFoundException e) {
                        LOG.warn("Failed to find device in onStartCommand: {}", device1);
                    } catch (Exception e) {
                        LOG.error("An exception was raised while handling the action {} for the device {}: ", action, device1, e);
                    }
                }
                break;
        }
        return START_STICKY;
    }

    private void handleAction(Intent intent, String action, GBDevice device) throws DeviceNotFoundException {
        if (ACTION_DISCONNECT.equals(intent.getAction())) {
            try {
                removeDeviceSupport(device);
            } catch (DeviceNotFoundException e) {
                LOG.error("Failed to find device in handleAction to disconnect: {}", device);
            }
            device.setState(GBDevice.State.NOT_CONNECTED);
            device.sendDeviceUpdateIntent(this);
            updateReceiversState();
            return;
        }

        DeviceActionHandler.handle(
                device,
                getDeviceSupport(device),
                this,
                intent,
                action
        );
    }

    private void removeDeviceSupport(GBDevice device) throws DeviceNotFoundException {
        DeviceStruct struct = getDeviceStruct(device);
        DeviceSupport support = struct.getDeviceSupport();
        if (support != null) {
            if (BuildConfig.DEBUG) {
                stressTestDispose(support);
            } else {
                support.dispose();
            }
        }
        setDeviceSupport(struct, null);
    }

    /**
     * Sets the struct's support, and keeps the support's auto-reconnect in step with the device's setting while it's
     * set.
     */
    private void setDeviceSupport(final DeviceStruct struct, @Nullable final DeviceSupport support) {
        final Job updates = autoReconnectUpdates.remove(struct);
        if (updates != null) {
            updates.cancel(null);
        }
        struct.setDeviceSupport(support);
        if (support != null) {
            autoReconnectUpdates.put(struct, autoReconnectUpdater.start(struct.getDevice().getAddress(), support));
        }
    }

    private DeviceStruct getDeviceStructOrNull(@NonNull final GBDevice device) {
        try {
            return getDeviceStruct(device);
        } catch (DeviceNotFoundException e) {
            LOG.trace("exception in getDeviceStructOrNull", e);
        }
        return null;
    }

    public DeviceStruct getDeviceStruct(GBDevice device) throws DeviceNotFoundException {
        if (device == null) {
            throw new DeviceNotFoundException("device is null");
        }
        for (DeviceStruct struct : deviceStructs) {
            if (struct.getDevice().equals(device)) {
                return struct;
            }
        }
        throw new DeviceNotFoundException(device);
    }

    public GBDevice getDeviceByAddress(String deviceAddress) throws DeviceNotFoundException {
        if (deviceAddress == null) {
            throw new DeviceNotFoundException(deviceAddress);
        }
        for (DeviceStruct struct : deviceStructs) {
            if (struct.getDevice().getAddress().equals(deviceAddress)) {
                return struct.getDevice();
            }
        }
        throw new DeviceNotFoundException(deviceAddress);
    }

    public GBDevice getDeviceByAddressOrNull(String deviceAddress) {
        GBDevice device = null;
        try {
            device = getDeviceByAddress(deviceAddress);
        } catch (DeviceNotFoundException e) {
            LOG.warn("exception in getDeviceByAddressOrNull", e);
        }
        return device;
    }

    private DeviceSupport getDeviceSupport(GBDevice device) throws DeviceNotFoundException {
        if (device == null) {
            throw new DeviceNotFoundException("null");
        }
        for (DeviceStruct struct : deviceStructs) {
            if (struct.getDevice().equals(device)) {
                DeviceSupport support = struct.getDeviceSupport();
                if (support == null)
                    throw new DeviceNotFoundException(device);

                return support;
            }
        }
        throw new DeviceNotFoundException(device);
    }

    private void startForeground() {
        GB.createNotificationChannels(this);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_DENIED)
                return;

            ServiceCompat.startForeground(this, GB.NOTIFICATION_ID, GB.createNotification(getString(R.string.gadgetbridge_running), this), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            ServiceCompat.startForeground(this, GB.NOTIFICATION_ID, GB.createNotification(getString(R.string.gadgetbridge_running), this), 0);
        }
    }

    private boolean isDeviceConnected(String deviceAddress) {
        for (DeviceStruct struct : deviceStructs) {
            if (struct.getDevice().getAddress().compareToIgnoreCase(deviceAddress) == 0) {
                return struct.getDevice().isConnected();
            }
        }
        return false;
    }

    private boolean isDeviceInitialized(GBDevice device) {
        return isDeviceInitialized(device.getAddress());
    }

    private boolean isDeviceInitialized(String deviceAddress) {
        for (DeviceStruct struct : deviceStructs) {
            if (struct.getDevice().getAddress().compareToIgnoreCase(deviceAddress) == 0) {
                return struct.getDevice().isInitialized();
            }
        }
        return false;
    }

    /**
     * Whether commands sent to a device would actually reach it.
     * <p>
     * {@link GBDevice#isInitialized()} also accepts {@link GBDevice.State#SCANNED}, which a device
     * sits in for seconds at a time while it is being scanned for, with no link to send anything
     * over. That is close enough for actions the user retries by hand, but not for one Sleep as
     * Android sends once and expects the wearable to act on.
     */
    private boolean hasLiveLink(GBDevice device) {
        for (DeviceStruct struct : deviceStructs) {
            if (struct.getDevice().getAddress().compareToIgnoreCase(device.getAddress()) == 0) {
                return struct.getDevice().getState().equalsOrHigherThan(GBDevice.State.INITIALIZED);
            }
        }
        return false;
    }

    private boolean isDeviceReconnecting(GBDevice device) {
        if ((device = getDeviceByAddressOrNull(device.getAddress())) != null) {
            return device.getState().equalsOrHigherThan(GBDevice.State.NOT_CONNECTED);
        }
        return false;
    }

    private void sendCachedNotifications(GBDevice device) {
        ArrayList<Intent> notifCache = cachedNotifications.get(device.getAddress());
        if (notifCache == null) return;
        try {
            while (!notifCache.isEmpty()) {
                handleAction(notifCache.remove(0), ACTION_NOTIFICATION, device);
            }
        } catch (DeviceNotFoundException e) {
            LOG.warn("Failed to find device in sendCachedNotifications: {}", device);
        }
    }

    @Nullable
    private GBDevice getSleepAsAndroidDevice() {
        final String address = GBApplication.getPrefs().getString(GBPrefs.SLEEP_AS_ANDROID_DEVICE, "");
        if (address.isEmpty()) {
            return null;
        }
        // Every known device is searched, not only the ones this service currently holds: those
        // cover connected devices and Bluetooth LE reconnect candidates, so a disconnected
        // wearable would never be found and so could never be connected on demand.
        final List<GBDevice> devices = GBApplication.app().getDeviceManager().getDevices();
        if (devices == null) {
            return null;
        }
        for (final GBDevice device : devices) {
            if (address.equals(device.getAddress())) {
                return device;
            }
        }
        return null;
    }

    /**
     * Sleep as Android starts tracking and rings its alarms whether or not the wearable happens to
     * be connected, so a disconnected provider is connected on demand. The connect is driven by the
     * held action, or by CHECK_CONNECTED when nothing is held, so an unreachable wearable is tried
     * once per hold window rather than once per action Sleep as Android sends. A device whose
     * auto-reconnect is off is never connected this way: {@link #connectToDevice} would otherwise
     * connect it anyway, as for a connect the user asked for.
     */
    private void connectForSleepAsAndroid(final Intent intent, final GBDevice device) {
        final String saaAction = intent.getStringExtra(EXTRA_SLEEP_AS_ANDROID_ACTION);

        if (pendingSleepAsAndroidAction.cancels(saaAction)) {
            LOG.debug("Sleep as Android action {} cancels whatever is held", saaAction);
            return;
        }

        JavaCoroutines.<Boolean>launch(applicationScope, c -> FlowKt.first(connectionSettings.getAutoReconnect(device.getAddress()), c), autoReconnect -> connectForSleepAsAndroid(intent, device, saaAction, autoReconnect));
    }

    private void connectForSleepAsAndroid(final Intent intent, final GBDevice device, final String saaAction, final boolean autoReconnect) {
        if (!autoReconnect) {
            LOG.debug("Dropping Sleep as Android action {}, auto-reconnect is off for {}", saaAction, device.getAliasOrName());
            return;
        }

        final boolean connectInFlight = pendingSleepAsAndroidAction.isPending();

        if (!pendingSleepAsAndroidAction.store(intent, device.getAddress())) {
            if (!connectInFlight && pendingSleepAsAndroidAction.wakes(saaAction)) {
                LOG.info("Connecting to {}, Sleep as Android is looking for it", device.getAliasOrName());
                connectToDevice(device, false);
                return;
            }
            LOG.debug("Dropping Sleep as Android action {}, {} is not connected", saaAction, device.getAliasOrName());
            return;
        }

        if (connectInFlight) {
            LOG.debug("Sleep as Android action {} takes over the connect already in flight", saaAction);
            return;
        }

        LOG.info("Connecting to {} to replay Sleep as Android action {}", device.getAliasOrName(), saaAction);
        connectToDevice(device, false);
    }

    private void sendPendingSleepAsAndroidAction(final GBDevice device) {
        if (!hasLiveLink(device)) {
            return;
        }

        if (device.getAddress().equals(getPrefs().getString(GBPrefs.SLEEP_AS_ANDROID_DEVICE, ""))) {
            pendingSleepAsAndroidAction.linkUp();
        }

        final Intent pending = pendingSleepAsAndroidAction.take(device.getAddress());
        if (pending == null) {
            return;
        }

        try {
            handleAction(pending, ACTION_SLEEP_AS_ANDROID, device);
        } catch (final Exception e) {
            LOG.error("Error while replaying Sleep as Android action to {}", device.getAliasOrName(), e);
        }
    }

    @Override
    public void onDestroy() {
        if (hasPrefs()) {
            getPrefs().getPreferences().unregisterOnSharedPreferenceChangeListener(this);
        }

        LOG.debug("DeviceCommunicationService is being destroyed");
        super.onDestroy();

        LocalBroadcastManager.getInstance(this).unregisterReceiver(mReceiver);
        deviceReceiversManager.onDestroy();

        unregisterReceiver(mBlueToothConnectReceiver);
        mBlueToothConnectReceiver = null;

        unregisterReceiver(mAutoConnectIntervalReceiver);
        mAutoConnectIntervalReceiver.destroy();
        mAutoConnectIntervalReceiver = null;

        for (GBDevice device : getGBDevices()) {
            try {
                removeDeviceSupport(device);
            } catch (DeviceNotFoundException e) {
                LOG.warn("Failed to find device in onDestroy: {}", device);
            }
        }
        for (final Job updates : autoReconnectUpdates.values()) {
            updates.cancel(null);
        }
        autoReconnectUpdates.clear();
        GB.removeNotification(GB.NOTIFICATION_ID, this); // need to do this because the updated notification won't be cancelled when service stops

        unregisterReceiver(bluetoothCommandReceiver);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        if (key == null) return;

        switch (key) {
            case GBPrefs.CHART_MAX_HEART_RATE, GBPrefs.CHART_MIN_HEART_RATE ->
                    HeartRateUtils.getInstance().updateCachedHeartRatePreferences();
            case GBPrefs.PREF_ALLOW_INTENT_API -> {
                allowBluetoothIntentApi = sharedPreferences.getBoolean(GBPrefs.PREF_ALLOW_INTENT_API, false);
                LOG.info("allowBluetoothIntentApi changed to {}", allowBluetoothIntentApi);
            }
            case GBPrefs.NAVIGATION_ALLOW_UNSUPPORTED_DEVICES -> updateReceiversState();
        }

        deviceReceiversManager.onSharedPreferenceChanged(sharedPreferences, key);
    }

    protected boolean hasPrefs() {
        return getPrefs().getPreferences() != null;
    }

    public GBPrefs getPrefs() {
        return GBApplication.getPrefs();
    }

    public GBDevice[] getGBDevices() {
        GBDevice[] devices = new GBDevice[deviceStructs.size()];
        for (int i = 0; i < devices.length; i++) {
            devices[i] = deviceStructs.get(i).getDevice();
        }
        return devices;
    }

    @Override
    @RequiresApi(api = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    public void onTimeout(int startId) {
        LOG.info("onTimeout startId={}", startId);
        super.onTimeout(startId);
    }

    @Override
    @RequiresApi(api = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    public void onTimeout(int startId, int fgsType) {
        LOG.info("onTimeout startId={} fgsType={}", startId, fgsType);
        super.onTimeout(startId, fgsType);
    }

    private static void stressTestDispose(DeviceSupport deviceSupport) {
        SharedPreferences pref = GBApplication.getDeviceSpecificSharedPrefs(deviceSupport.getDevice().getAddress());
        final boolean extra = pref.getBoolean(PREF_DEVICE_STRESS_TEST_DISPOSE, false);

        LOG.debug("stress test - dispose(normal)");
        deviceSupport.dispose();
        if (extra) {
            LOG.debug("stress test - dispose(extra)");
            deviceSupport.dispose();
        }
    }

    private static boolean stressTestConnect(DeviceSupport deviceSupport) {
        SharedPreferences pref = GBApplication.getDeviceSpecificSharedPrefs(deviceSupport.getDevice().getAddress());

        final int extras = pref.getInt(PREF_DEVICE_STRESS_TEST_CONNECT_COUNT, 0);
        final boolean parallel = pref.getBoolean(PREF_DEVICE_STRESS_TEST_CONNECT_PARALLEL, false);

        LOG.debug("stress test - connect() extras:{} parallel:{}", extras, parallel);

        StressTestConnect[] testers = new StressTestConnect[extras + 1];
        for (int i = 0; i < testers.length; i++) {
            testers[i] = new StressTestConnect(i, deviceSupport);
        }

        if (parallel) {
            // parallel calls
            for (int i = 0; i < testers.length; i++) {
                testers[i].start();
            }
            for (int i = testers.length - 1; 0 <= i; i--) {
                // reverse order to increase chances that something "interesting" happens
                try {
                    testers[i].join(0L);
                } catch (final Throwable t) {
                    LOG.debug("stress test - connect(#{}) join exception", i, t);
                }
            }
            LOG.debug("stress test - connect() parallel => {}", testers[0].result);
            return testers[0].result;
        } else {
            // serial calls
            for (int i = 0; i < testers.length; i++) {
                testers[i].run();
            }
            LOG.debug("stress test - connect() serial => {}", testers[0].result);
            return testers[0].result;
        }
    }

    private static class StressTestConnect extends Thread {
        private final int i;
        private final DeviceSupport support;
        boolean result;

        StressTestConnect(int index, DeviceSupport deviceSupport) {
            i = index;
            support = deviceSupport;
        }

        @Override
        public void run() {
            LOG.debug("stress test - connect(#{})", i);
            try {
                result = support.connect();
                LOG.debug("stress test - connect(#{}) => {}", i, result);
            } catch (Throwable t) {
                LOG.error("stress test - connect(#{}) exception", i, t);
            }
        }
    }
}
