package dev.dimly.muse;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public class DimTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!Settings.canDrawOverlays(this) && !ShizukuHelper.active(this)) {
            Intent i = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= 34) {
                PendingIntent pi = PendingIntent.getActivity(this, 0, i,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                startActivityAndCollapse(pi);
            } else {
                startActivityAndCollapse(i);
            }
            return;
        }
        boolean on = Prefs.enabled(this);
        DimService.start(this, on ? DimService.ACTION_OFF : DimService.ACTION_ON);
        // Pref flips inside the service; reflect the intended state now.
        Tile tile = getQsTile();
        if (tile != null) {
            tile.setState(on ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE);
            if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle(on ? "OFF" : Prefs.level(this) + "%");
            tile.updateTile();
        }
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean on = Prefs.enabled(this)
                && (Settings.canDrawOverlays(this) || ShizukuHelper.active(this));
        tile.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle(on ? Prefs.level(this) + "%" : "OFF");
        tile.updateTile();
    }
}
