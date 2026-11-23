package nodomain.freeyourgadget.gadgetbridge.externalevents.weatherpush;

import android.app.BroadcastOptions;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.UUID;

public final class WeatherPush {
    public static final String NTFY_PKG = "io.heckel.ntfy";
    static final String ACTION_REGISTER = "org.unifiedpush.android.distributor.REGISTER";
    static final String ACTION_UNREGISTER = "org.unifiedpush.android.distributor.UNREGISTER";
    static final String ACTION_GENERIC_WEATHER =
        "nodomain.freeyourgadget.gadgetbridge.ACTION_GENERIC_WEATHER";

    private WeatherPush() {}

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("weather_push", Context.MODE_PRIVATE);
    }

    public static synchronized String token(Context c) {
        SharedPreferences p = prefs(c);
        String t = p.getString("token", null);
        if (t == null) {
            t = UUID.randomUUID().toString();
            p.edit().putString("token", t).apply();
        }
        return t;
    }

    public static String endpoint(Context c) {
        return prefs(c).getString("endpoint", null);
    }

    public static String status(Context c) {
        return prefs(c).getString("status", "not registered");
    }

    static void setStatus(Context c, String s) {
        prefs(c).edit().putString("status", s).apply();
    }

    public static void register(Context c) {
        Intent i = new Intent(ACTION_REGISTER);
        i.setPackage(NTFY_PKG);
        i.putExtra("token", token(c));
        // AND_3 fallback for Android < 14: ntfy reads creatorPackage
        i.putExtra("pi", PendingIntent.getBroadcast(
            c, 0, new Intent(), PendingIntent.FLAG_IMMUTABLE));
        send(c, i);
        setStatus(c, "register sent, waiting for endpoint");
    }

    public static void unregister(Context c) {
        Intent i = new Intent(ACTION_UNREGISTER);
        i.setPackage(NTFY_PKG);
        i.putExtra("token", token(c));
        send(c, i);
        prefs(c).edit().remove("endpoint").apply();
        setStatus(c, "unregister sent");
    }

    private static void send(Context c, Intent i) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            BroadcastOptions o = BroadcastOptions.makeBasic();
            o.setShareIdentityEnabled(true); // ntfy needs sentFromPackage on Android 14+
            c.sendBroadcast(i, null, o.toBundle());
        } else {
            c.sendBroadcast(i);
        }
    }
}
