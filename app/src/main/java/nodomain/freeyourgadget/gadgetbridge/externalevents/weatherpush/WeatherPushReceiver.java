package nodomain.freeyourgadget.gadgetbridge.externalevents.weatherpush;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

public class WeatherPushReceiver extends BroadcastReceiver {
    private static final String TAG = "WeatherPush";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        // Receiver is exported: ignore anything without our secret token
        String token = intent.getStringExtra("token");
        if (token == null || !token.equals(WeatherPush.token(ctx))) {
            Log.w(TAG, "bad token, ignoring " + intent.getAction());
            return;
        }
        switch (intent.getAction()) {
            case "org.unifiedpush.android.connector.NEW_ENDPOINT": {
                String ep = intent.getStringExtra("endpoint");
                if (ep != null) {
                    WeatherPush.prefs(ctx).edit().putString("endpoint", ep).apply();
                    WeatherPush.setStatus(ctx, "registered");
                }
                break;
            }
            case "org.unifiedpush.android.connector.REGISTRATION_FAILED":
                WeatherPush.setStatus(ctx, "failed: " + intent.getStringExtra("reason")
                    + " (enable UnifiedPush in ntfy settings)");
                break;
            case "org.unifiedpush.android.connector.UNREGISTERED":
                WeatherPush.prefs(ctx).edit().remove("endpoint").apply();
                WeatherPush.setStatus(ctx, "unregistered");
                break;
            case "org.unifiedpush.android.connector.MESSAGE": {
                byte[] b = intent.getByteArrayExtra("bytesMessage");
                if (b == null) return;
                String json = new String(b, StandardCharsets.UTF_8);
                try {
                    new JSONObject(json); // validate only
                } catch (Exception e) {
                    Log.w(TAG, "invalid json: " + e.getMessage());
                    return;
                }
                Intent w = new Intent(WeatherPush.ACTION_GENERIC_WEATHER);
                w.setPackage(ctx.getPackageName());
                w.putExtra("WeatherJson", json);
                ctx.sendBroadcast(w);
                Log.i(TAG, "forwarded weather, " + b.length + " bytes");
                break;
            }
            default:
                break;
        }
    }
}
