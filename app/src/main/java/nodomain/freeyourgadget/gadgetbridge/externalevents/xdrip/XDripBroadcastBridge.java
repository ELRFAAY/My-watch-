/*  Copyright (C) 2026 Gadgetbridge contributors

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
package nodomain.freeyourgadget.gadgetbridge.externalevents.xdrip;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.eveningoutpost.dexdrip.services.broadcastservice.models.Settings;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.service.AlarmCallManager;
import nodomain.freeyourgadget.gadgetbridge.util.Prefs;

/**
 * Client for the xDrip+ "Broadcast Service" API, which Juggluco/JugglucoNG also implement.
 * <p>
 * Gadgetbridge registers itself as a watch app with the selected glucose app, then receives BG
 * updates and alarms. Alarms ring on the watch as a call ({@link AlarmCallManager}); accepting or
 * rejecting the call acknowledges the alarm in the source app with {@code snooze_alarm} (source's default
 * snooze length) or, if the user chose "stop", {@code cancel_alarm}. xDrip+ always gets {@code snooze_alarm}.
 * Juggluco needs the fork that handles these (upstream Juggluco ignores them).
 * Everything sent to the glucose app is targeted with {@link Intent#setPackage}.
 */
public class XDripBroadcastBridge extends BroadcastReceiver {
    private static final Logger LOG = LoggerFactory.getLogger(XDripBroadcastBridge.class);

    public static final String PREF_ENABLED = "xdrip_bridge_enabled";
    public static final String PREF_SOURCE = "xdrip_bridge_source";
    public static final String PREF_ALARM_CALLS = "xdrip_bridge_alarm_calls";
    /// What accepting/rejecting the alarm call on the watch does in the source app: "snooze" or "stop"
    public static final String PREF_WATCH_ACTION = "xdrip_bridge_watch_action";
    static final String WATCH_ACTION_SNOOZE = "snooze";
    static final String WATCH_ACTION_STOP = "stop";

    public static final String PACKAGE_XDRIP = "com.eveningoutpost.dexdrip";

    /// Client -> glucose app
    static final String ACTION_TO_SOURCE = "com.eveningoutpost.dexdrip.watch.wearintegration.BROADCAST_SERVICE_RECEIVER";
    /// Glucose app -> client
    static final String ACTION_FROM_SOURCE = "com.eveningoutpost.dexdrip.watch.wearintegration.BROADCAST_SERVICE_SENDER";

    static final String EXTRA_FUNCTION = "FUNCTION";
    static final String EXTRA_PACKAGE = "PACKAGE";
    static final String EXTRA_SETTINGS = "SETTINGS";
    static final String EXTRA_ALERT_TYPE = "ALERT_TYPE";

    static final String FUNCTION_SET_SETTINGS = "set_settings";
    static final String FUNCTION_UPDATE_BG_FORCE = "update_bg_force";
    static final String FUNCTION_UPDATE_BG = "update_bg";
    static final String FUNCTION_ALARM = "alarm";
    static final String FUNCTION_CANCEL_ALARM = "cancel_alarm";
    static final String FUNCTION_SNOOZE_ALARM = "snooze_alarm";
    static final String FUNCTION_START = "start";
    static final String FUNCTION_REPLY_MSG = "reply_msg";

    static final String ALARM_ID_PREFIX = "xdrip-bridge:";

    /// Juggluco forgets its clients when it restarts (they're kept only in memory) and never sends "start".
    /// It sends an alarm only once, when it first goes off, so a missed registration means a missed alarm:
    /// register again every minute.
    private static final long REGISTER_INTERVAL_MILLIS = 60 * 1000;

    private final Context context;
    private final String sourcePackage;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable registerTask = new Runnable() {
        @Override
        public void run() {
            register();
            handler.postDelayed(this, REGISTER_INTERVAL_MILLIS);
        }
    };

    @Nullable
    private static volatile GlucoseReading lastReading;

    private XDripBroadcastBridge(final Context context, final String sourcePackage) {
        this.context = context.getApplicationContext();
        this.sourcePackage = sourcePackage;
    }

    /** @return a started bridge if enabled in the preferences, otherwise null */
    @Nullable
    public static XDripBroadcastBridge startIfEnabled(final Context context) {
        final Prefs prefs = GBApplication.getPrefs();
        if (!prefs.getBoolean(PREF_ENABLED, false)) {
            return null;
        }
        final String source = prefs.getString(PREF_SOURCE, PACKAGE_XDRIP);
        final XDripBroadcastBridge bridge = new XDripBroadcastBridge(context, source);
        bridge.start();
        return bridge;
    }

    public static boolean isBridgePreference(@Nullable final String key) {
        return PREF_ENABLED.equals(key) || PREF_SOURCE.equals(key);
    }

    /** The last BG value received from the glucose app since Gadgetbridge started, if any. */
    @Nullable
    public static GlucoseReading getLastReading() {
        return lastReading;
    }

    private void start() {
        LOG.info("Starting xDrip+ broadcast bridge with {}", sourcePackage);
        ContextCompat.registerReceiver(context, this, new IntentFilter(ACTION_FROM_SOURCE), ContextCompat.RECEIVER_EXPORTED);
        handler.post(registerTask);
    }

    public void stop() {
        LOG.info("Stopping xDrip+ broadcast bridge");
        handler.removeCallbacks(registerTask);
        try {
            context.unregisterReceiver(this);
        } catch (final IllegalArgumentException e) {
            LOG.warn("Bridge receiver was not registered");
        }
    }

    private void register() {
        final Settings settings = new Settings(context.getPackageName(), 0, 0, false);
        // xDrip+ registers clients on set_settings; Juggluco only on update_bg_force.
        // update_bg_force also makes both send the current value right away.
        sendToSource(FUNCTION_SET_SETTINGS, settings, null);
        sendToSource(FUNCTION_UPDATE_BG_FORCE, settings, null);
    }


    private void sendToSource(final String function, @Nullable final Settings settings, @Nullable final String alertType) {
        final Intent intent = new Intent(ACTION_TO_SOURCE);
        intent.setPackage(sourcePackage);
        intent.putExtra(EXTRA_FUNCTION, function);
        intent.putExtra(EXTRA_PACKAGE, context.getPackageName());
        if (settings != null) {
            intent.putExtra(EXTRA_SETTINGS, settings);
        }
        if (alertType != null) {
            intent.putExtra(EXTRA_ALERT_TYPE, alertType);
        }
        intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        LOG.debug("Sending {} to {}", function, sourcePackage);
        context.sendBroadcast(intent);
    }

    @Override
    public void onReceive(final Context ctx, final Intent intent) {
        final Bundle extras;
        try {
            extras = intent.getExtras();
        } catch (final RuntimeException e) {
            // e.g. BadParcelableException for a class we don't know
            LOG.warn("Failed to read broadcast from glucose app", e);
            return;
        }
        if (extras == null) {
            return;
        }
        final String function = extras.getString(EXTRA_FUNCTION, "");
        switch (function) {
            case FUNCTION_UPDATE_BG:
            case FUNCTION_UPDATE_BG_FORCE:
                onGlucose(extras);
                break;
            case FUNCTION_ALARM:
                onAlarm(extras.getString("type"), extras.getString("message"));
                break;
            case FUNCTION_CANCEL_ALARM:
                LOG.info("Glucose app cancelled its alarm");
                AlarmCallManager.getInstance().stop(alarmId(extras.getString("type")));
                stopAnyBridgeAlarm();
                break;
            case FUNCTION_START:
                LOG.info("Glucose app (re)started, registering again");
                register();
                break;
            case FUNCTION_REPLY_MSG:
                LOG.info("Glucose app replied: {} ({})", extras.getString("REPLY_MSG"), extras.getString("REPLY_CODE"));
                break;
            default:
                LOG.debug("Ignoring glucose app function '{}'", function);
        }
    }

    private void onGlucose(final Bundle extras) {
        if (!extras.containsKey("bg.valueMgdl")) {
            return;
        }
        final GlucoseReading reading = new GlucoseReading(
                extras.getDouble("bg.valueMgdl"),
                extras.getDouble("bg.deltaValueMgdl"),
                extras.getString("bg.deltaName"),
                extras.getLong("bg.timeStamp"),
                extras.getBoolean("bg.isStale"),
                extras.getBoolean("doMgdl", true)
        );
        lastReading = reading;
        LOG.info("Glucose from {}: {}", sourcePackage, reading);
    }

    private void onAlarm(@Nullable final String type, @Nullable final String message) {
        LOG.info("Alarm from {}: type={} message={}", sourcePackage, type, message);
        if (!GBApplication.getPrefs().getBoolean(PREF_ALARM_CALLS, true)) {
            return;
        }
        final String text = message != null && !message.isEmpty() ? message : "Glucose alarm";
        AlarmCallManager.getInstance().start(
                alarmId(type),
                sourcePackage,
                sourceName(),
                text,
                AlarmCallManager.DEFAULT_TIMEOUT_MILLIS,
                (alarmId, result) -> onAlarmCallResult(type, result)
        );
    }

    private void onAlarmCallResult(@Nullable final String type, @NonNull final AlarmCallManager.Result result) {
        switch (result) {
            case ACCEPTED:
            case REJECTED:
                acknowledge(type);
                break;
            default:
                // Timeout, mute, replaced, preempted, stopped: the source app keeps alerting by its own rules
                LOG.debug("Alarm call ended with {}, not acknowledging", result);
        }
    }

    private void acknowledge(@Nullable final String type) {
        final String alertType = type != null ? type : "BG_ALERT_TYPE";
        final boolean stop = !PACKAGE_XDRIP.equals(sourcePackage) // xDrip+: snooze only, cancel_alarm not verified
                && WATCH_ACTION_STOP.equals(GBApplication.getPrefs().getString(PREF_WATCH_ACTION, WATCH_ACTION_SNOOZE));
        final String function = stop ? FUNCTION_CANCEL_ALARM : FUNCTION_SNOOZE_ALARM;
        LOG.info("Acknowledging {} alarm in {} with {}", alertType, sourcePackage, function);
        sendToSource(function, null, alertType);
    }

    private void stopAnyBridgeAlarm() {
        // cancel_alarm carries no type in xDrip+; stop the common ones
        AlarmCallManager.getInstance().stop(alarmId("BG_ALERT_TYPE"));
        AlarmCallManager.getInstance().stop(alarmId("bg_missed_alerts"));
        AlarmCallManager.getInstance().stop(alarmId(null));
    }

    private String sourceName() {
        if (PACKAGE_XDRIP.equals(sourcePackage)) {
            return "xDrip+";
        }
        if (sourcePackage.startsWith("tk.glucodata.ng")) {
            return "JugglucoNG";
        }
        if (sourcePackage.startsWith("tk.glucodata")) {
            return "Juggluco";
        }
        return sourcePackage;
    }

    static String alarmId(@Nullable final String type) {
        return ALARM_ID_PREFIX + (type != null ? type : "");
    }

    public static final class GlucoseReading {
        public final double valueMgdl;
        public final double deltaMgdl;
        @Nullable
        public final String deltaName;
        public final long timestamp;
        public final boolean stale;
        public final boolean displayMgdl;

        GlucoseReading(final double valueMgdl, final double deltaMgdl, @Nullable final String deltaName,
                       final long timestamp, final boolean stale, final boolean displayMgdl) {
            this.valueMgdl = valueMgdl;
            this.deltaMgdl = deltaMgdl;
            this.deltaName = deltaName;
            this.timestamp = timestamp;
            this.stale = stale;
            this.displayMgdl = displayMgdl;
        }

        @NonNull
        @Override
        public String toString() {
            return valueMgdl + " mg/dL, delta " + deltaMgdl + " (" + deltaName + "), at " + timestamp + (stale ? ", stale" : "");
        }
    }
}
