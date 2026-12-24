package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Non-filtering remote-key bridge for the TCL G10 / C6KS Google TV 12 firmware.
 *
 * It reads only WindowManager debug lines. It never requests or filters accessibility key events,
 * so normal key dispatch (especially held volume) remains owned by Android and the TV firmware.
 * READ_LOGS must be granted explicitly over ADB by the installer after the owner opts in.
 */
public final class TclRemoteKeyService extends AccessibilityService {
    private static final String TAG = "TclRemoteKeyService";
    private static final Pattern KEY_DOWN = Pattern.compile(
            "handleKeyBeforeQueueing.*action=ACTION_DOWN, keyCode=([^,} ]+),.*repeatCount=0");
    private static final long RESTART_DELAY_MS = 1500L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean stopping;
    private Process reader;
    private Thread readerThread;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        if (!isSupportedG10()) {
            Log.i(TAG, "Not a supported TCL G10 firmware; service remains inactive");
            disableSelf();
            return;
        }
        if (checkSelfPermission("android.permission.READ_LOGS")
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "READ_LOGS is not granted; enable this optional helper through the ADB installer");
            return;
        }
        stopping = false;
        startReader();
    }

    private boolean isSupportedG10() {
        String manufacturer = android.os.Build.MANUFACTURER;
        String device = android.os.Build.DEVICE;
        String product = android.os.Build.PRODUCT;
        return manufacturer != null && manufacturer.toLowerCase(Locale.ROOT).contains("tcl")
                && ("G10".equalsIgnoreCase(device)
                    || (product != null && product.toUpperCase(Locale.ROOT).startsWith("G10_4K")));
    }

    private void startReader() {
        if (stopping || readerThread != null) return;
        readerThread = new Thread(() -> {
            try {
                Process process = new ProcessBuilder("logcat", "-v", "brief", "-T", "1",
                        "-s", "WindowManager:D").redirectErrorStream(true).start();
                reader = process;
                try (BufferedReader input = new BufferedReader(
                        new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while (!stopping && (line = input.readLine()) != null) {
                        Matcher match = KEY_DOWN.matcher(line);
                        if (match.find()) dispatchKey(match.group(1));
                    }
                }
                process.waitFor();
            } catch (IOException | InterruptedException error) {
                if (error instanceof InterruptedException) Thread.currentThread().interrupt();
                Log.w(TAG, "WindowManager log reader stopped", error);
            } finally {
                reader = null;
                readerThread = null;
                if (!stopping) handler.postDelayed(this::startReader, RESTART_DELAY_MS);
            }
        }, "tcl-window-key-reader");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    private void dispatchKey(String rawCode) {
        String code = rawCode.trim().toUpperCase(Locale.ROOT);
        switch (code) {
            case "83":
            case "KEYCODE_NOTIFICATION":
                openSettings();
                break;
            case "4062":
                launchPackage("com.netflix.ninja");
                break;
            case "4065":
                launchPackage("com.google.android.youtube.tv");
                break;
            case "4099":
                launchPackage("com.amazon.amazonvideo.livingroom");
                break;
            case "4020":
                launchTclChannel();
                break;
            default:
                // Unknown and ordinary keys deliberately pass through untouched.
        }
    }

    private void openSettings() {
        // Prefer the same non-activity overlay used by HomeKeyService. A translucent Activity can
        // immediately lose the foreground task on TCL firmware, so the gear appears to do nothing
        // or falls through to the stock Settings screen instead of showing our side panel.
        HomeKeyService helper = HomeKeyService.running;
        if (helper != null) {
            QuickSettingsOverlay.toggle(helper);
            Log.i(TAG, "Opened launcher quick settings overlay from TCL remote key");
            return;
        }
        // The TCL log bridge can be enabled without the general key helper. Keep a visible fallback
        // in that configuration rather than silently dropping the Settings press.
        try {
            startActivity(new Intent(this, QuickSettingsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException error) {
            Log.w(TAG, "Launcher quick settings could not be opened", error);
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException | SecurityException fallback) {
                Log.w(TAG, "TV Settings could not be opened", fallback);
            }
        }
    }

    private void launchPackage(String packageName) {
        try {
            Intent launch = getPackageManager().getLeanbackLaunchIntentForPackage(packageName);
            if (launch == null) launch = getPackageManager().getLaunchIntentForPackage(packageName);
            if (launch != null) startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            else Log.i(TAG, "Mapped app is not installed: " + packageName);
        } catch (ActivityNotFoundException | SecurityException error) {
            Log.w(TAG, "Mapped app could not be opened: " + packageName, error);
        }
    }

    private void launchTclChannel() {
        // TCL's Live TV / channel guide is com.tcl.tv on the documented G10 firmware.
        launchPackage("com.tcl.tv");
    }

    @Override
    public void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent event) {
        // This service subscribes only to the minimal announcement event type; no event data is needed.
    }

    @Override
    public void onInterrupt() {
        stopReader();
    }

    @Override
    public void onDestroy() {
        stopReader();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void stopReader() {
        stopping = true;
        Process process = reader;
        if (process != null) process.destroy();
        Thread thread = readerThread;
        if (thread != null) thread.interrupt();
        reader = null;
        readerThread = null;
    }
}
