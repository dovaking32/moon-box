package com.moon.ball;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

/** Auto-start the ball after reboot, if overlay permission is still granted. */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "MoonBall";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        if (!Prefs.autoStart(context)) {
            Log.i(TAG, "boot: auto-start off in Settings, not starting ball");
            return;
        }
        if (!Settings.canDrawOverlays(context)) {
            Log.i(TAG, "boot: overlay not granted, not starting ball");
            return;
        }
        try {
            Intent svc = new Intent(context, OverlayService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(svc);
            } else {
                context.startService(svc);
            }
            Log.i(TAG, "boot: ball service start requested");
        } catch (Exception e) {
            // Android 12+ foreground-service-from-background restrictions can
            // reject this; the user can still start the ball from the app.
            Log.w(TAG, "boot: could not start ball service: " + e);
        }
    }
}
