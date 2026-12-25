package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Settings-key panel hosted by the running accessibility service. Unlike a translucent Activity,
 * an accessibility overlay does not replace the foreground app's task or lifecycle.
 */
final class QuickSettingsOverlay {
    private static QuickSettingsOverlay current;

    private final AccessibilityService service;
    private final WindowManager windows;
    private final View root;

    private QuickSettingsOverlay(AccessibilityService service) {
        this.service = service;
        Context themed = LauncherLocale.wrap(service);
        windows = (WindowManager) service.getSystemService(Context.WINDOW_SERVICE);
        root = LayoutInflater.from(themed).inflate(R.layout.activity_quick_settings, null, false);

        if (themed.getResources().getBoolean(R.bool.rtl_menu_bar)) {
            View panel = root.findViewById(R.id.panel);
            FrameLayout.LayoutParams position = (FrameLayout.LayoutParams) panel.getLayoutParams();
            position.gravity = Gravity.TOP | Gravity.LEFT;
            int inset = position.getMarginEnd();
            position.setMarginEnd(0);
            position.setMargins(inset, position.topMargin, 0, position.bottomMargin);
            panel.setLayoutParams(position);
        }

        root.setOnClickListener(v -> hide());
        LinearLayout rows = root.findViewById(R.id.rows);
        addRow(rows, R.drawable.ic_settings, R.string.tv_settings, 0,
                SystemSettings.intent(service, Settings.ACTION_SETTINGS));
        addRow(rows, R.drawable.ic_livetv, R.string.quick_channels, 0,
                SystemSettings.channelsIntent(service));
        addRow(rows, R.drawable.ic_picture, R.string.quick_picture, 0,
                SystemSettings.displayIntent(service));
        addRow(rows, R.drawable.ic_wifi, R.string.quick_network, 0,
                SystemSettings.intent(service, Settings.ACTION_WIFI_SETTINGS));
        addRow(rows, R.drawable.ic_apps, R.string.quick_apps, R.string.quick_apps_hint,
                SystemSettings.intent(service, Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
        // Through Home so the launcher can rebuild after the saved customisation changes.
        addRow(rows, R.drawable.ic_home_settings, R.string.launcher_settings, 0,
                new Intent(service, MainActivity.class).setAction(MainActivity.ACTION_LAUNCHER_SETTINGS));
    }

    static boolean isShowing() {
        return current != null;
    }

    static void toggle(AccessibilityService service) {
        if (current != null) {
            hide(service);
            return;
        }
        QuickSettingsOverlay overlay = new QuickSettingsOverlay(service);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.dimAmount = 0.20f;
        try {
            overlay.windows.addView(overlay.root, params);
            current = overlay;
            // Focus only after attachment; before addView Android has no window to focus.
            View panel = overlay.root.findViewById(R.id.panel);
            panel.setAlpha(0f);
            panel.setTranslationX(34f);
            panel.animate().alpha(1f).translationX(0f).setDuration(220L).start();
            overlay.root.post(() -> {
                LinearLayout attachedRows = overlay.root.findViewById(R.id.rows);
                if (attachedRows != null && attachedRows.getChildCount() > 0) {
                    attachedRows.getChildAt(0).requestFocus();
                }
            });
        } catch (RuntimeException unavailable) {
            Toast.makeText(service, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    static void hide(AccessibilityService service) {
        QuickSettingsOverlay overlay = current;
        if (overlay != null) overlay.hide();
    }

    private void hide() {
        if (current == this) current = null;
        try {
            windows.removeViewImmediate(root);
        } catch (IllegalArgumentException ignored) {
            // The accessibility service may already have removed its windows.
        }
    }

    private void addRow(LinearLayout rows, int icon, int title, int status, Intent target) {
        View row = LayoutInflater.from(root.getContext()).inflate(R.layout.item_quick_menu, rows, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        // The overlay owns focus while it is visible. Some TV firmwares route the next
        // remote Settings press to the focused row instead of HomeKeyService.onKeyEvent().
        // Handle both observed Settings keycodes here as a fallback so the same key closes it.
        row.setOnKeyListener((view, event) -> {
            int code = event.getKeyCode();
            if (code != KeyEvent.KEYCODE_SETTINGS && code != 83) return false;
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) hide();
            return true;
        });
        row.setOnClickListener(v -> {
            hide();
            try {
                service.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                Toast.makeText(service, R.string.not_available, Toast.LENGTH_SHORT).show();
            }
        });
        rows.addView(row);
    }
}
