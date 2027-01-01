package dev.dimly.muse;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int BG = 0xFF0B0B10;
    private static final int CARD = 0xFF17171F;
    private static final int TEXT = 0xFFF2F2F7;
    private static final int MUTED = 0xFF9A9AB0;
    private static final int ACCENT = 0xFF8E8EA8;

    private TextView levelText;
    private TextView statusText;
    private Button toggleButton;
    private Button permissionButton;
    private SeekBar seek;
    private Switch minSwitch;
    private Switch shizukuSwitch;
    private android.widget.CompoundButton.OnCheckedChangeListener shizukuListener;
    private TextView shizukuStatus;

    private final rikka.shizuku.Shizuku.OnBinderReceivedListener binderReceived =
            () -> runOnUiThread(this::refresh);
    private final rikka.shizuku.Shizuku.OnBinderDeadListener binderDead =
            () -> runOnUiThread(this::refresh);
    private final rikka.shizuku.Shizuku.OnRequestPermissionResultListener permResult =
            (requestCode, grantResult) -> runOnUiThread(() -> {
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    grantViaShizuku();
                }
                refresh();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        int pad = dp(24);
        root.setPadding(pad, dp(56), pad, pad);

        TextView title = text("Dimly", 30, TEXT, true);
        root.addView(title);
        TextView sub = text("最低輝度より暗く", 14, MUTED, false);
        sub.setPadding(0, dp(4), 0, dp(32));
        root.addView(sub);

        levelText = text("", 64, TEXT, true);
        levelText.setGravity(Gravity.CENTER);
        root.addView(levelText);

        TextView levelLabel = text("暗さ", 13, MUTED, false);
        levelLabel.setGravity(Gravity.CENTER);
        levelLabel.setPadding(0, 0, 0, dp(16));
        root.addView(levelLabel);

        seek = new SeekBar(this);
        seek.setMax(Prefs.MAX_LEVEL);
        seek.setProgress(Prefs.level(this));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                levelText.setText(progress + "%");
                if (fromUser) DimService.setLevel(MainActivity.this, progress);
            }

            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        root.addView(seek);

        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        presets.setPadding(0, dp(16), 0, dp(28));
        for (int p : new int[]{20, 40, 60, 80}) {
            Button b = chip(p + "%");
            b.setOnClickListener(v -> {
                seek.setProgress(p);
                DimService.setLevel(this, p);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(4), 0, dp(4), 0);
            presets.addView(b, lp);
        }
        root.addView(presets);

        toggleButton = new Button(this);
        toggleButton.setTextSize(18);
        toggleButton.setAllCaps(false);
        toggleButton.setPadding(0, dp(14), 0, dp(14));
        toggleButton.setOnClickListener(v -> toggle());
        root.addView(toggleButton);

        permissionButton = chip("「他のアプリの上に表示」を許可する");
        permissionButton.setOnClickListener(v -> requestOverlayPermission());
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        pp.setMargins(0, dp(16), 0, 0);
        root.addView(permissionButton, pp);

        LinearLayout minRow = new LinearLayout(this);
        minRow.setOrientation(LinearLayout.HORIZONTAL);
        minRow.setGravity(Gravity.CENTER_VERTICAL);
        minRow.setPadding(dp(16), dp(14), dp(16), dp(14));
        minRow.setBackground(rounded(CARD, 16));
        LinearLayout.LayoutParams mr = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        mr.setMargins(0, dp(16), 0, 0);
        TextView minLabel = text("システム輝度も最低にする", 15, TEXT, false);
        minRow.addView(minLabel, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        minSwitch = new Switch(this);
        minSwitch.setChecked(Prefs.minBrightness(this));
        minSwitch.setOnCheckedChangeListener((v, checked) -> {
            Prefs.setMinBrightness(this, checked);
            if (checked && !Settings.System.canWrite(this)) {
                Intent i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
                Toast.makeText(this, "「システム設定の変更」を許可してください",
                        Toast.LENGTH_LONG).show();
            } else if (Prefs.enabled(this)) {
                DimService.start(this, DimService.ACTION_ON);
            }
        });
        minRow.addView(minSwitch);
        root.addView(minRow, mr);

        // ---- Shizuku ---------------------------------------------------
        LinearLayout shizukuCard = new LinearLayout(this);
        shizukuCard.setOrientation(LinearLayout.VERTICAL);
        shizukuCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        shizukuCard.setBackground(rounded(CARD, 16));
        LinearLayout.LayoutParams sc = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        sc.setMargins(0, dp(16), 0, 0);

        LinearLayout shizukuRow = new LinearLayout(this);
        shizukuRow.setOrientation(LinearLayout.HORIZONTAL);
        shizukuRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView shizukuLabel = text("Shizukuモード", 15, TEXT, false);
        shizukuRow.addView(shizukuLabel, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        shizukuSwitch = new Switch(this);
        shizukuSwitch.setChecked(Prefs.shizukuMode(this));
        shizukuSwitch.setOnCheckedChangeListener(shizukuListener = (v, checked) -> {
            Prefs.setShizukuMode(this, checked);
            if (checked) {
                if (!ShizukuHelper.isRunning()) {
                    Toast.makeText(this, "Shizukuが起動していません",
                            Toast.LENGTH_LONG).show();
                } else if (!ShizukuHelper.hasPermission()) {
                    ShizukuHelper.requestPermission();
                } else {
                    grantViaShizuku();
                }
            }
            if (Prefs.enabled(this)) {
                DimService.start(this, DimService.ACTION_ON);
            }
            refresh();
        });
        shizukuRow.addView(shizukuSwitch);
        shizukuCard.addView(shizukuRow);

        shizukuStatus = text("", 13, MUTED, false);
        shizukuStatus.setPadding(0, dp(6), 0, 0);
        shizukuStatus.setLineSpacing(0, 1.3f);
        shizukuCard.addView(shizukuStatus);
        root.addView(shizukuCard, sc);

        statusText = text("", 13, MUTED, false);
        statusText.setPadding(0, dp(20), 0, 0);
        statusText.setLineSpacing(0, 1.3f);
        root.addView(statusText);

        setContentView(root);

        try {
            rikka.shizuku.Shizuku.addBinderReceivedListenerSticky(binderReceived);
            rikka.shizuku.Shizuku.addBinderDeadListener(binderDead);
            rikka.shizuku.Shizuku.addRequestPermissionResultListener(permResult);
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        try {
            rikka.shizuku.Shizuku.removeBinderReceivedListener(binderReceived);
            rikka.shizuku.Shizuku.removeBinderDeadListener(binderDead);
            rikka.shizuku.Shizuku.removeRequestPermissionResultListener(permResult);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void grantViaShizuku() {
        new Thread(() -> {
            String result = ShizukuHelper.grantSelfPermissions(this);
            runOnUiThread(() -> {
                Toast.makeText(this, result, Toast.LENGTH_SHORT).show();
                refresh();
            });
        }).start();
    }

    private void refresh() {
        boolean canOverlay = Settings.canDrawOverlays(this);
        boolean shizukuActive = ShizukuHelper.active(this);
        boolean on = Prefs.enabled(this) && (canOverlay || shizukuActive);
        levelText.setText(Prefs.level(this) + "%");
        if (seek.getProgress() != Prefs.level(this)) {
            seek.setProgress(Prefs.level(this));
        }
        toggleButton.setText(on ? "OFF にする" : "ON にする");
        toggleButton.setTextColor(on ? TEXT : BG);
        toggleButton.setBackground(rounded(on ? CARD : TEXT, 16));
        permissionButton.setVisibility(
                canOverlay || shizukuActive ? View.GONE : View.VISIBLE);
        if (shizukuSwitch.isChecked() != Prefs.shizukuMode(this)) {
            // Sync without firing the listener.
            shizukuSwitch.setOnCheckedChangeListener(null);
            shizukuSwitch.setChecked(Prefs.shizukuMode(this));
            shizukuSwitch.setOnCheckedChangeListener(shizukuListener);
        }
        shizukuStatus.setText(!ShizukuHelper.isRunning()
                ? "Shizuku未起動。起動すると、オーバーレイ不要でシステム側の減光が使えます。"
                : !ShizukuHelper.hasPermission()
                ? "Shizuku起動中。オンにすると許可ダイアログが出ます。"
                : "Shizuku接続済み。オンにすると権限も自動付与されます。");
        statusText.setText(canOverlay || shizukuActive
                ? "クイック設定に Dimly タイルを追加すると、ワンタップで切り替えられます。\n"
                + "通知からも ±10% 調整できます。"
                : "画面全体に黒いフィルターを重ねるため、「他のアプリの上に表示」の許可が必要です。");
    }

    private void toggle() {
        if (!Settings.canDrawOverlays(this) && !ShizukuHelper.active(this)) {
            requestOverlayPermission();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        boolean on = Prefs.enabled(this);
        DimService.start(this, on ? DimService.ACTION_OFF : DimService.ACTION_ON);
        // Service updates the pref; refresh after a short delay.
        toggleButton.postDelayed(this::refresh, 400);
    }

    private void requestOverlayPermission() {
        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        startActivity(i);
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button chip(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(14);
        b.setTextColor(TEXT);
        b.setAllCaps(false);
        b.setBackground(rounded(CARD, 14));
        return b;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
