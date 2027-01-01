package dev.dimly.muse;

import android.content.Context;
import android.content.pm.PackageManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuRemoteProcess;

/**
 * Optional Shizuku integration.
 *
 * In Shizuku mode Dimly dims through Android's built-in
 * "reduce bright colors" accessibility feature
 * (Settings.Secure reduce_bright_colors_activated / _level), which the
 * compositor applies below the hardware minimum brightness. That needs
 * no overlay window and also covers the status/navigation bars.
 *
 * Shizuku can also grant Dimly the overlay / notification / write-settings
 * permissions, so the manual Settings trips are unnecessary.
 */
final class ShizukuHelper {
    static final int REQUEST_CODE = 1001;

    private ShizukuHelper() {}

    static boolean isRunning() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable e) {
            return false;
        }
    }

    static boolean hasPermission() {
        try {
            return isRunning()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable e) {
            return false;
        }
    }

    static void requestPermission() {
        try {
            if (isRunning() && !hasPermission()) {
                Shizuku.requestPermission(REQUEST_CODE);
            }
        } catch (Throwable ignored) {
        }
    }

    /** True when Shizuku mode is selected and actually usable right now. */
    static boolean active(Context c) {
        return Prefs.shizukuMode(c) && hasPermission();
    }

    // ---- Dimming via reduce_bright_colors (call off the main thread) ------

    static boolean applyDim(int level) {
        int lv = Math.max(0, Math.min(100, level));
        int a = runShell("settings put secure reduce_bright_colors_level " + lv);
        int b = runShell("settings put secure reduce_bright_colors_activated 1");
        return a == 0 && b == 0;
    }

    static boolean clearDim() {
        return runShell("settings put secure reduce_bright_colors_activated 0") == 0;
    }

    /** Grants Dimly its special permissions. Call off the main thread. */
    static String grantSelfPermissions(Context context) {
        if (!isRunning()) return "Shizukuが起動していません";
        if (!hasPermission()) return "Shizukuの許可がまだありません";
        String pkg = context.getPackageName();
        runShell("cmd appops set --uid " + pkg + " SYSTEM_ALERT_WINDOW allow");
        runShell("cmd appops set " + pkg + " SYSTEM_ALERT_WINDOW allow");
        runShell("cmd appops set --uid " + pkg + " WRITE_SETTINGS allow");
        runShell("cmd appops set " + pkg + " WRITE_SETTINGS allow");
        runShell("pm grant " + pkg + " android.permission.POST_NOTIFICATIONS");
        boolean overlay = android.provider.Settings.canDrawOverlays(context);
        return overlay
                ? "権限を付与しました"
                : "付与を試みましたが、オーバーレイ許可が確認できませんでした";
    }

    static int runShell(String command) {
        try {
            // Shizuku 13 removed the public Shizuku.newProcess() helper, so
            // go through the service binder directly.
            IShizukuService service = IShizukuService.Stub.asInterface(Shizuku.getBinder());
            if (service == null) return -1;
            IRemoteProcess remote = service.newProcess(
                    new String[]{"sh", "-c", command}, null, null);
            if (remote == null) return -1;
            Constructor<ShizukuRemoteProcess> ctor =
                    ShizukuRemoteProcess.class.getDeclaredConstructor(IRemoteProcess.class);
            ctor.setAccessible(true);
            Process process = ctor.newInstance(remote);
            Thread drain = new Thread(() -> {
                try (BufferedReader in = new BufferedReader(
                        new InputStreamReader(process.getInputStream()));
                     BufferedReader err = new BufferedReader(
                             new InputStreamReader(process.getErrorStream()))) {
                    while (in.readLine() != null) { /* discard */ }
                    while (err.readLine() != null) { /* discard */ }
                } catch (Exception ignored) {
                }
            });
            drain.start();
            int code = process.waitFor();
            drain.join(1000);
            return code;
        } catch (Throwable e) {
            return -1;
        }
    }
}
