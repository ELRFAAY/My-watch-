package nodomain.freeyourgadget.gadgetbridge.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.os.Handler;
import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.robolectric.Shadows;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventCallControl;
import nodomain.freeyourgadget.gadgetbridge.model.CallSpec;
import nodomain.freeyourgadget.gadgetbridge.model.NotificationSpec;
import nodomain.freeyourgadget.gadgetbridge.test.TestBase;

public class AlarmCallManagerTest extends TestBase {
    private final List<CallSpec> sent = new ArrayList<>();
    private final List<String> results = new ArrayList<>();
    private AlarmCallManager manager;

    @Before
    public void setUpManager() {
        sent.clear();
        results.clear();
        manager = new AlarmCallManager(sent::add, new Handler(Looper.getMainLooper()));
    }

    private void start(final String id, final long timeout) {
        manager.start(id, "tk.glucodata.ng", "Juggluco", "LOW 3.4", timeout,
                (alarmId, result) -> results.add(alarmId + ":" + result));
    }

    @Test
    public void startSendsVoipIncomingCall() {
        start("a1", 0);
        assertEquals(1, sent.size());
        final CallSpec call = sent.get(0);
        assertEquals(CallSpec.CALL_INCOMING, call.getCommand());
        assertTrue(call.isVoip());
        assertEquals("LOW 3.4", call.getName());
        assertEquals("tk.glucodata.ng", call.getSourceAppId());
        assertTrue(call.getKey().startsWith("0|tk.glucodata.ng|"));
        assertTrue(manager.isActive());
    }

    @Test
    public void alarmTextIsSentAsNotificationBeforeTheCall() {
        final List<NotificationSpec> notifications = new ArrayList<>();
        manager = new AlarmCallManager(sent::add, notifications::add, 2000, new Handler(Looper.getMainLooper()));
        start("a1", 0);
        assertEquals(1, notifications.size());
        assertEquals("LOW 3.4", notifications.get(0).getTitle());
        assertEquals("tk.glucodata.ng", notifications.get(0).getSourceAppId());
        assertTrue("call waits for the notification", sent.isEmpty());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2000));
        assertEquals(1, sent.size());
        assertEquals(CallSpec.CALL_INCOMING, sent.get(0).getCommand());
    }

    @Test
    public void stopDuringNotificationLeadNeverRings() {
        final List<NotificationSpec> notifications = new ArrayList<>();
        manager = new AlarmCallManager(sent::add, notifications::add, 2000, new Handler(Looper.getMainLooper()));
        start("a1", 0);
        manager.stop("a1");
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2000));
        for (final CallSpec call : sent) {
            assertNotEquals(CallSpec.CALL_INCOMING, call.getCommand());
        }
    }

    @Test
    public void rejectIsConsumedEndsCallAndNotifies() {
        start("a1", 0);
        assertTrue(manager.onCallControl(GBDeviceEventCallControl.Event.REJECT));
        assertEquals(List.of("a1:REJECTED"), results);
        assertEquals(CallSpec.CALL_END, sent.get(1).getCommand());
        assertFalse(manager.isActive());
        // a second event is a normal call event again
        assertFalse(manager.onCallControl(GBDeviceEventCallControl.Event.REJECT));
    }

    @Test
    public void acceptAndMuteAreReported() {
        start("a1", 0);
        manager.onCallControl(GBDeviceEventCallControl.Event.ACCEPT);
        start("a2", 0);
        manager.onCallControl(GBDeviceEventCallControl.Event.IGNORE);
        assertEquals(List.of("a1:ACCEPTED", "a2:MUTED"), results);
    }

    @Test
    public void noActiveAlarmLeavesEventsToTelephony() {
        assertFalse(manager.onCallControl(GBDeviceEventCallControl.Event.REJECT));
        assertTrue(sent.isEmpty());
    }

    @Test
    public void realCallPreemptsWithoutSendingCallEnd() {
        start("a1", 0);
        final CallSpec ownEcho = sent.get(0);
        manager.onCallStateSent(ownEcho); // our own call going out must not preempt
        assertTrue(manager.isActive());

        final CallSpec real = new CallSpec();
        real.setCommand(CallSpec.CALL_INCOMING);
        real.setNumber("+5511999999999");
        manager.onCallStateSent(real);

        assertEquals(List.of("a1:PREEMPTED"), results);
        assertEquals(1, sent.size());
        assertFalse(manager.onCallControl(GBDeviceEventCallControl.Event.REJECT));
    }

    @Test
    public void stopEndsOnlyMatchingAlarm() {
        start("a1", 0);
        manager.stop("other");
        assertTrue(manager.isActive());
        manager.stop("a1");
        assertEquals(List.of("a1:STOPPED"), results);
        assertEquals(CallSpec.CALL_END, sent.get(1).getCommand());
    }

    @Test
    public void newAlarmReplacesOld() {
        start("a1", 0);
        start("a2", 0);
        assertEquals(List.of("a1:REPLACED"), results);
        assertNotEquals(sent.get(0).getKey(), sent.get(1).getKey());
        manager.onCallControl(GBDeviceEventCallControl.Event.REJECT);
        assertEquals(List.of("a1:REPLACED", "a2:REJECTED"), results);
    }

    @Test
    public void timeoutEndsCall() {
        start("a1", 30_000);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(29));
        assertTrue(results.isEmpty());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertEquals(List.of("a1:TIMEOUT"), results);
        assertEquals(CallSpec.CALL_END, sent.get(1).getCommand());
    }

    @Test
    public void timeoutCancelledAfterReject() {
        start("a1", 30_000);
        manager.onCallControl(GBDeviceEventCallControl.Event.REJECT);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(60));
        assertEquals(List.of("a1:REJECTED"), results);
    }
}
