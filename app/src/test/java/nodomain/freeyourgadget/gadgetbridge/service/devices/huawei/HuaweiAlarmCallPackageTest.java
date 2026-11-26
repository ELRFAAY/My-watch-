package nodomain.freeyourgadget.gadgetbridge.service.devices.huawei;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import nodomain.freeyourgadget.gadgetbridge.model.CallSpec;

public class HuaweiAlarmCallPackageTest {
    private static CallSpec alarmCall() {
        final CallSpec callSpec = new CallSpec();
        callSpec.setSourceAppId("tk.glucodata");
        callSpec.setKey("0|tk.glucodata|123||0");
        return callSpec;
    }

    @Test
    public void defaultsToSkype() {
        final CallSpec callSpec = alarmCall();
        assertEquals("tk.glucodata", HuaweiAlarmCallPackage.apply(callSpec, null));
        assertEquals("com.skype.raider", callSpec.getSourceAppId());
        assertEquals("0|com.skype.raider|123||0", callSpec.getKey());
    }

    @Test
    public void usesTheChosenApp() {
        final CallSpec callSpec = alarmCall();
        HuaweiAlarmCallPackage.apply(callSpec, "com.whatsapp");
        assertEquals("com.whatsapp", callSpec.getSourceAppId());
        assertEquals("0|com.whatsapp|123||0", callSpec.getKey());
    }

    @Test
    public void sourceKeepsTheRealApp() {
        final CallSpec callSpec = alarmCall();
        assertEquals("tk.glucodata", HuaweiAlarmCallPackage.apply(callSpec, "source"));
        assertEquals("tk.glucodata", callSpec.getSourceAppId());
        assertEquals("0|tk.glucodata|123||0", callSpec.getKey());
    }
}
