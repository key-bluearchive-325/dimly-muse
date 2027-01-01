package dev.dimly.muse;

import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * Draws a translucent black overlay over the whole screen, making the
 * display appear darker than the hardware minimum brightness.
 */
public class DimService extends Service {
    static final String ACTION_ON = "dev.dimly.muse.ON";
    static final String ACTION_OFF = "dev.dimly.muse.OFF";
    static final String ACTION_SET = "dev.dimly.muse.SET";
    static final String ACTION_UP = "dev.dimly.muse.UP";
    static final String ACTION_DOWN = "dev.dimly.muse.DOWN";
    static final String EXTRA_LEVEL = "level";

    private static final String CHANNEL = "dimly";
    private static final int NOTIF_ID = 1;

    private WindowManager wm;
    private View overlay;
    private WindowManager.LayoutParams params;
    private ValueAnimator animator;
    private float currentAlpha = 0f;

    static void start(Context c, String action) {
        Intent i = new Intent(c, DimService.class).setAction(action);
        c.startForegroundService(i);
    }

    static void setLevel(Context c, int level) {
        Prefs.setLevel(c, level);
        if (Prefs.enabled(c)) {
            Intent i = new Intent(c, DimService.class)
                    .setAction(ACTION_SET)
                    .putExtra(EXTRA_LEVEL, Prefs.clamp(level));
            c.startForegroundService(i);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        // Must be called promptly after startForegroundService, even when
        // we are about to stop again.
        startForeground(NOTIF_ID, buildNotification());
        if (ACTION_OFF.equals(action)) {
            Prefs.setEnabled(this, false);
            restoreBrightness();
            if (ShizukuHelper.hasPermission()) {
                new Thread(ShizukuHelper::clearDim).start();
            }
            fadeOutAndStop();
            return START_NOT_STICKY;
        }
        boolean shizuku = ShizukuHelper.active(this);
        if (!shizuku && !Settings.canDrawOverlays(this)) {
            Prefs.setEnabled(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }
        Prefs.setEnabled(this, true);
        if (ACTION_UP.equals(action)) {
            Prefs.setLevel(this, Prefs.level(this) + 10);
        } else if (ACTION_DOWN.equals(action)) {
            Prefs.setLevel(this, Prefs.level(this) - 10);
        } else if (ACTION_SET.equals(action) && intent.hasExtra(EXTRA_LEVEL)) {
            Prefs.setLevel(this, intent.getIntExtra(EXTRA_LEVEL, Prefs.level(this)));
        }
        // Refresh notification with the (possibly new) level.
        startForeground(NOTIF_ID, buildNotification());
        applyMinBrightness();
        if (shizuku) {
            removeOverlay();
            int level = Prefs.level(this);
            new Thread(() -> ShizukuHelper.applyDim(level)).start();
        } else {
            showOverlay();
            animateAlpha(Prefs.level(this) / 100f);
        }
        return START_STICKY;
    }

    private void showOverlay() {
        if (overlay != null) return;
        overlay = new View(this);
        overlay.setBackgroundColor(Color.BLACK);
        overlay.setAlpha(currentAlpha);

        Point size = realDisplaySize();
        params = new WindowManager.LayoutParams(
                size.x, size.y,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 0;
        params.y = 0;
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        wm.addView(overlay, params);
    }

    private Point realDisplaySize() {
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Rect b = wm.getCurrentWindowMetrics().getBounds();
            // Bounds may exclude system bars; add headroom, NO_LIMITS allows it.
            return new Point(b.width(), b.height() + 400);
        }
        Point p = new Point();
        wm.getDefaultDisplay().getRealSize(p);
        return p;
    }

    private void animateAlpha(float target) {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(currentAlpha, target);
        animator.setDuration(350);
        animator.addUpdateListener(a -> {
            currentAlpha = (float) a.getAnimatedValue();
            if (overlay != null) overlay.setAlpha(currentAlpha);
        });
        animator.start();
    }

    private void fadeOutAndStop() {
        if (overlay == null) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(currentAlpha, 0f);
        animator.setDuration(300);
        animator.addUpdateListener(a -> {
            currentAlpha = (float) a.getAnimatedValue();
            if (overlay != null) overlay.setAlpha(currentAlpha);
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                removeOverlay();
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
        });
        animator.start();
    }

    private void removeOverlay() {
        if (overlay != null) {
            try {
                wm.removeView(overlay);
            } catch (IllegalArgumentException ignored) {
            }
            overlay = null;
        }
    }

    // ---- Optional: also pin system brightness to its minimum -------------

    private void applyMinBrightness() {
        if (!Prefs.minBrightness(this) || !Settings.System.canWrite(this)) return;
        try {
            int prev = Settings.System.getInt(getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS);
            int prevMode = Settings.System.getInt(getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE);
            if (!Prefs.get(this).contains("prev_brightness")) {
                Prefs.get(this).edit()
                        .putInt("prev_brightness", prev)
                        .putInt("prev_brightness_mode", prevMode)
                        .apply();
            }
            Settings.System.putInt(getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, 0);
        } catch (Settings.SettingNotFoundException ignored) {
        }
    }

    private void restoreBrightness() {
        if (!Settings.System.canWrite(this)) return;
        if (!Prefs.get(this).contains("prev_brightness")) return;
        int prev = Prefs.get(this).getInt("prev_brightness", 128);
        int prevMode = Prefs.get(this).getInt("prev_brightness_mode",
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        Prefs.get(this).edit()
                .remove("prev_brightness")
                .remove("prev_brightness_mode")
                .apply();
        Settings.System.putInt(getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS, prev);
        Settings.System.putInt(getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE, prevMode);
    }

    // ---- Notification -----------------------------------------------------

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL, "Dimly", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_tile)
                .setContentTitle("Dimly " + Prefs.level(this) + "%")
                .setContentText("最低輝度より暗くしています")
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(action("−10%", ACTION_DOWN, 1))
                .addAction(action("+10%", ACTION_UP, 2))
                .addAction(action("OFF", ACTION_OFF, 3))
                .build();
    }

    private Notification.Action action(String label, String act, int req) {
        Intent i = new Intent(this, DimService.class).setAction(act);
        PendingIntent pi = PendingIntent.getService(this, req, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(null, label, pi).build();
    }

    @Override
    public void onDestroy() {
        if (animator != null) animator.cancel();
        removeOverlay();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
