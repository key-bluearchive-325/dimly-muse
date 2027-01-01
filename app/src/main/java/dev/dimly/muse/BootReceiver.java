package dev.dimly.muse;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        if (Prefs.enabled(context)
                && (Settings.canDrawOverlays(context) || Prefs.shizukuMode(context))) {
            DimService.start(context, DimService.ACTION_ON);
        }
    }
}
