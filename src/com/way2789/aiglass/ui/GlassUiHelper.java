package com.way2789.aiglass.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;

/**
 * v1.8: iOS dark 3-tier stacked shell helpers.
 *
 * The screen is a plain vertical LinearLayout with three opaque tiers — fixed top bar, weighted
 * middle content host, fixed bottom dock — so nothing ever draws over or shows through another
 * tier. No backdrop blur and no translucent alpha layers are used anywhere.
 *
 *  - setupStackedShell(): full-screen deep space background with transparent system bars; system
 *    bar / cutout / IME insets become padding on the fixed top and bottom tiers (and side insets on
 *    the root), so the three tiers never overlap and the bottom dock rises above the keyboard;
 *  - applyPillOutline(): rounded outline clipping for cards;
 *  - attachGlassTap(): squishy iOS-like touch feedback (scale down on press, spring back).
 */
public final class GlassUiHelper {

    private GlassUiHelper() {
    }

    public static int dp(View view, float value) {
        if (view == null) return Math.round(value);
        return Math.round(view.getResources().getDisplayMetrics().density * value);
    }

    /**
     * Edge-to-edge opaque shell: transparent system bars over the deep space dark root, with the
     * status bar / cutout inset added on top of the fixed top tier and the navigation bar / IME
     * inset added below the fixed bottom tier. The weighted middle tier shrinks to fit, so the
     * top bar, content and bottom dock stay in separate rows and never overlap.
     */
    public static void setupStackedShell(Activity activity, View root, View topZone, View bottomZone) {
        if (activity == null || root == null) return;
        Window window = activity.getWindow();
        try {
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            window.setBackgroundDrawable(new ColorDrawable(0xFF0B0D13));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.setDecorFitsSystemWindows(false);
                window.setNavigationBarContrastEnforced(false);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.setStatusBarContrastEnforced(false);
                }
            } else {
                window.getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            }
        } catch (Exception ignored) {
        }

        // Keep the XML base paddings of the two fixed tiers and add the system insets on top of them.
        final int topBaseL = topZone != null ? topZone.getPaddingLeft() : 0;
        final int topBaseT = topZone != null ? topZone.getPaddingTop() : 0;
        final int topBaseR = topZone != null ? topZone.getPaddingRight() : 0;
        final int topBaseB = topZone != null ? topZone.getPaddingBottom() : 0;
        final int botBaseL = bottomZone != null ? bottomZone.getPaddingLeft() : 0;
        final int botBaseT = bottomZone != null ? bottomZone.getPaddingTop() : 0;
        final int botBaseR = bottomZone != null ? bottomZone.getPaddingRight() : 0;
        final int botBaseB = bottomZone != null ? bottomZone.getPaddingBottom() : 0;

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = 0;
            int bottom = 0;
            int ime = 0;
            int left = 0;
            int right = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                android.graphics.Insets cutout = insets.getInsets(WindowInsets.Type.displayCutout());
                android.graphics.Insets keyboard = insets.getInsets(WindowInsets.Type.ime());
                top = Math.max(bars.top, cutout.top);
                bottom = Math.max(bars.bottom, cutout.bottom);
                ime = keyboard.bottom;
                left = Math.max(bars.left, cutout.left);
                right = Math.max(bars.right, cutout.right);
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }
            // Landscape cutout / side insets go on the root so each tier keeps its own padding.
            v.setPadding(left, 0, right, 0);
            if (topZone != null) {
                topZone.setPadding(topBaseL, top + topBaseT, topBaseR, topBaseB);
            }
            if (bottomZone != null) {
                int bottomInset = Math.max(bottom, ime);
                bottomZone.setPadding(botBaseL, botBaseT, botBaseR, bottomInset + botBaseB);
            }
            return insets;
        });
        root.requestApplyInsets();
    }

    /** Rounded clip outline for opaque cards (bars, docks, sheets, thumbnails). */
    public static void applyPillOutline(View view, float radiusDp) {
        if (view == null) return;
        final float radiusPx = radiusDp * view.getResources().getDisplayMetrics().density;
        view.setClipToOutline(true);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radiusPx);
            }
        });
        view.invalidateOutline();
    }

    /**
     * Squishy iOS-style touch feedback: scales the view down while pressed and springs back on
     * release. Returning false keeps the view's own ripple and click handling intact.
     */
    public static void attachGlassTap(final View view) {
        if (view == null) return;
        final float pressedScale = 0.94f;
        final DecelerateInterpolator interpolator = new DecelerateInterpolator();
        view.setOnTouchListener((v, event) -> {
            if (event == null) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.animate().cancel();
                    v.animate().scaleX(pressedScale).scaleY(pressedScale)
                            .setDuration(80).setInterpolator(interpolator).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.animate().cancel();
                    v.animate().scaleX(1f).scaleY(1f)
                            .setDuration(150).setInterpolator(interpolator).start();
                    break;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getX() - v.getWidth() / 2f;
                    float dy = event.getY() - v.getHeight() / 2f;
                    boolean inside = Math.abs(dx) <= v.getWidth() && Math.abs(dy) <= v.getHeight();
                    if (!inside) {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                    }
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    public static void attachGlassTap(View root, int... ids) {
        if (root == null || ids == null) return;
        for (int id : ids) {
            View v = root.findViewById(id);
            if (v != null) attachGlassTap(v);
        }
    }
}
