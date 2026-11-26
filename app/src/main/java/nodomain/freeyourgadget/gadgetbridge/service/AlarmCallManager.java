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
package nodomain.freeyourgadget.gadgetbridge.service;

import android.app.Notification;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventCallControl;
import nodomain.freeyourgadget.gadgetbridge.model.CallSpec;
import nodomain.freeyourgadget.gadgetbridge.model.NotificationSpec;
import nodomain.freeyourgadget.gadgetbridge.model.NotificationType;

/**
 * Rings an alarm on the connected devices as if it were an (app/VoIP) incoming call, and reports
 * what the user did on the watch back to a {@link Listener} instead of to the phone's telephony.
 * <p>
 * Only one alarm call is active at a time. While it is active, call-control events from the
 * devices (accept / reject / mute) are consumed here and never reach
 * {@link nodomain.freeyourgadget.gadgetbridge.service.receivers.GBCallControlReceiver}. A real
 * call (any other call state sent to the devices) takes priority and ends the alarm call.
 */
public final class AlarmCallManager {
    private static final Logger LOG = LoggerFactory.getLogger(AlarmCallManager.class);

    public static final long DEFAULT_TIMEOUT_MILLIS = 60_000;
    /// The GT 4 ignores a call end that arrives before it has shown the call and keeps ringing, so a call stopped
    /// right after it started is ended this long after the start instead
    static final long MIN_RING_MILLIS = 2_000;
    private static final String KEY_TAG = "gbalarmcall";

    public enum Result {
        /** The user accepted the call on the device. */
        ACCEPTED,
        /** The user rejected (hung up) the call on the device. */
        REJECTED,
        /** The user muted the call on the device. */
        MUTED,
        /** Nobody interacted with the call before the timeout. */
        TIMEOUT,
        /** {@link #stop} was called (e.g. the alarm was handled in the source app). */
        STOPPED,
        /** A newer alarm call replaced this one. */
        REPLACED,
        /** A real phone or VoIP call took over the device. */
        PREEMPTED,
    }

    public interface Listener {
        void onAlarmCallResult(@NonNull String alarmId, @NonNull Result result);
    }

    public interface CallSender {
        void send(@NonNull CallSpec callSpec);
    }

    public interface NotificationSender {
        void send(@NonNull NotificationSpec notificationSpec);
    }

    private static final AlarmCallManager INSTANCE = new AlarmCallManager(
            callSpec -> GBApplication.deviceService().onSetCallState(callSpec),
            notificationSpec -> GBApplication.deviceService().onNotification(notificationSpec),
            new Handler(Looper.getMainLooper())
    );

    public static AlarmCallManager getInstance() {
        return INSTANCE;
    }

    private final CallSender sender;
    @Nullable
    private final NotificationSender notificationSender;
    @Nullable
    private final Handler handler;

    @Nullable
    private ActiveAlarm active;

    @VisibleForTesting
    AlarmCallManager(final CallSender sender, @Nullable final Handler handler) {
        this(sender, null, handler);
    }

    @VisibleForTesting
    AlarmCallManager(final CallSender sender,
                     @Nullable final NotificationSender notificationSender,
                     @Nullable final Handler handler) {
        this.sender = sender;
        this.notificationSender = notificationSender;
        this.handler = handler;
    }

    /**
     * Start ringing. Replaces any alarm call already ringing.
     *
     * @param alarmId     caller-chosen id, reported back to the listener
     * @param sourceAppId package of the app that raised the alarm (used for the icon on some devices)
     * @param sourceName  human-readable name of that app
     * @param text        what the watch shows as the caller, e.g. "LOW 3.4 ↓"
     * @param timeoutMillis stop ringing and report {@link Result#TIMEOUT} after this long; 0 = never
     */
    public void start(@NonNull final String alarmId,
                      @Nullable final String sourceAppId,
                      @Nullable final String sourceName,
                      @NonNull final String text,
                      final long timeoutMillis,
                      @NonNull final Listener listener) {
        final ActiveAlarm replaced;
        final ActiveAlarm alarm;
        synchronized (this) {
            replaced = active;
            alarm = new ActiveAlarm(alarmId, buildKey(alarmId, sourceAppId), sourceAppId, sourceName, text, listener);
            active = alarm;
        }
        if (replaced != null) {
            LOG.info("Alarm call {} replaced by {}", replaced.alarmId, alarmId);
            cancelTimeout(replaced);
            notify(replaced, Result.REPLACED);
        }

        final CallSpec callSpec = new CallSpec();
        callSpec.setCommand(CallSpec.CALL_INCOMING);
        callSpec.setVoip(true);
        callSpec.setName(text);
        callSpec.setSourceName(sourceName);
        callSpec.setSourceAppId(sourceAppId);
        callSpec.setKey(alarm.key);
        callSpec.setCategory(Notification.CATEGORY_CALL);

        LOG.info("Starting alarm call {} from {}", alarmId, sourceAppId);
        sender.send(callSpec);

        if (timeoutMillis > 0 && handler != null) {
            alarm.timeout = () -> finish(alarm, Result.TIMEOUT, true);
            handler.postDelayed(alarm.timeout, timeoutMillis);
        }
    }

    /** Stop ringing the given alarm (no-op if it is not the active one). */
    public void stop(@NonNull final String alarmId) {
        final ActiveAlarm alarm;
        synchronized (this) {
            alarm = active;
        }
        if (alarm == null || !alarm.alarmId.equals(alarmId)) {
            LOG.debug("Alarm call {} is not active, nothing to stop", alarmId);
            return;
        }
        finish(alarm, Result.STOPPED, true);
    }

    public synchronized boolean isActive() {
        return active != null;
    }

    /** Whether {@code key} is the key of the alarm call that is ringing now. */
    public synchronized boolean isAlarmCallKey(@Nullable final String key) {
        return active != null && active.key.equals(key);
    }

    /**
     * Called for every call-control event coming from a device.
     *
     * @return true if the event belonged to the active alarm call and must not reach telephony
     */
    public boolean onCallControl(@NonNull final GBDeviceEventCallControl.Event event) {
        final ActiveAlarm alarm;
        synchronized (this) {
            alarm = active;
        }
        if (alarm == null) {
            return false;
        }
        final Result result;
        switch (event) {
            case ACCEPT:
            case START:
                result = Result.ACCEPTED;
                break;
            case REJECT:
            case END:
                result = Result.REJECTED;
                break;
            case IGNORE:
                result = Result.MUTED;
                break;
            default:
                return false;
        }
        LOG.info("Alarm call {}: {} on device", alarm.alarmId, event);
        finish(alarm, result, true);
        return true;
    }

    /**
     * Called for every call state sent to the devices. Any call that is not ours (a real phone or
     * VoIP call) takes over the device, so the alarm call is dropped without sending CALL_END.
     */
    public void onCallStateSent(@Nullable final CallSpec callSpec) {
        if (callSpec == null) {
            return;
        }
        final int command = callSpec.getCommand();
        if (command != CallSpec.CALL_INCOMING && command != CallSpec.CALL_OUTGOING && command != CallSpec.CALL_START) {
            return;
        }
        final ActiveAlarm alarm;
        synchronized (this) {
            alarm = active;
        }
        if (alarm == null || alarm.key.equals(callSpec.getKey())) {
            return;
        }
        LOG.info("Alarm call {} preempted by another call", alarm.alarmId);
        finish(alarm, Result.PREEMPTED, false);
    }

    private void finish(final ActiveAlarm alarm, final Result result, final boolean endCall) {
        synchronized (this) {
            if (active != alarm) {
                return; // already finished
            }
            active = null;
        }
        cancelTimeout(alarm);
        if (endCall) {
            final long ringingFor = SystemClock.elapsedRealtime() - alarm.startedAt;
            if (ringingFor < MIN_RING_MILLIS && handler != null) {
                handler.postDelayed(() -> {
                    synchronized (this) {
                        if (active != null) {
                            return; // a newer alarm call is ringing, don't end it
                        }
                    }
                    sendCallEnd(alarm);
                }, MIN_RING_MILLIS - ringingFor);
            } else {
                sendCallEnd(alarm);
            }
        }
        if (leavesNotification(result)) {
            sendNotification(alarm);
        }
        notify(alarm, result);
    }

    /// After the call, the alarm text stays on the watch as a normal notification, unless the alarm was
    /// handled elsewhere (stopped in the source app, replaced, or a real call took over)
    private static boolean leavesNotification(final Result result) {
        switch (result) {
            case ACCEPTED:
            case REJECTED:
            case MUTED:
            case TIMEOUT:
                return true;
            default:
                return false;
        }
    }

    private void sendNotification(final ActiveAlarm alarm) {
        if (notificationSender == null) {
            return;
        }
        final NotificationSpec notification = new NotificationSpec();
        notification.setType(NotificationType.UNKNOWN);
        notification.setSourceAppId(alarm.sourceAppId);
        notification.setSourceName(alarm.sourceName);
        notification.setTitle(alarm.sourceName); // null: the watch shows the app name
        notification.setBody(alarm.text);
        notification.setCategory(Notification.CATEGORY_ALARM);
        notificationSender.send(notification);
    }

    private void sendCallEnd(final ActiveAlarm alarm) {
        final CallSpec end = new CallSpec();
        end.setCommand(CallSpec.CALL_END);
        end.setVoip(true);
        end.setKey(alarm.key);
        end.setSourceAppId(alarm.sourceAppId);
        sender.send(end);
    }

    private void cancelTimeout(final ActiveAlarm alarm) {
        if (alarm.timeout != null && handler != null) {
            handler.removeCallbacks(alarm.timeout);
        }
    }

    private static void notify(final ActiveAlarm alarm, final Result result) {
        LOG.info("Alarm call {} finished: {}", alarm.alarmId, result);
        try {
            alarm.listener.onAlarmCallResult(alarm.alarmId, result);
        } catch (final Exception e) {
            LOG.error("Alarm call listener failed", e);
        }
    }

    /**
     * Huawei watches send this key back when a button is pressed, and expect the
     * "0|package|id||0" layout used for real notifications.
     */
    private static String buildKey(final String alarmId, @Nullable final String sourceAppId) {
        final int id = Objects.hash(KEY_TAG, alarmId, System.nanoTime()) & Integer.MAX_VALUE;
        return "0|" + (sourceAppId != null ? sourceAppId : "") + "|" + id + "||0";
    }

    private static final class ActiveAlarm {
        final String alarmId;
        final String key;
        @Nullable
        final String sourceAppId;
        @Nullable
        final String sourceName;
        final String text;
        final Listener listener;
        final long startedAt = SystemClock.elapsedRealtime();
        @Nullable
        Runnable timeout;

        ActiveAlarm(final String alarmId, final String key, @Nullable final String sourceAppId,
                    @Nullable final String sourceName, final String text, final Listener listener) {
            this.alarmId = alarmId;
            this.key = key;
            this.sourceAppId = sourceAppId;
            this.sourceName = sourceName;
            this.text = text;
            this.listener = listener;
        }
    }
}
