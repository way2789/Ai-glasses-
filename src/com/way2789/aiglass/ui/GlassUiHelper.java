package com.way2789.aiglass.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;

/**
 * v1.7: Apple Liquid Glass Z-layer shell helpers.
 *
 *  - setupEdgeToEdge(): full-screen canvas with transparent system bars, floating top capsule and
 *    floating bottom shell (WindowInsets for status bar / notch / navigation bar / IME keyboard);
 *  - applyPillOutline(): rounded outline clipping for glass surfaces;
 *  - applyGlassBlur() / clearGlassBlur(): API 31+ RenderEffect backdrop blur for modal sheets with a
 *    dim fallback on API 28~30;
 *  - attachGlassTap(): squishy touch feedback (scale down on press, spring back on release) that
 *    keeps the normal ripple / performClick behaviour.
 */
public final class GlassUiHelper {

    private static final int TOP_GAP_DP = 8;
    private static final int BOTTOM_GAP_DP = 8;
    private static final int SIDE_GAP_DP = 8;

    private GlassUiHelper() {
    }

    public static int dp(View view, float value) {
        if (view == null) return Math.round(value);
        return Math.round(view.getResources().getDisplayMetrics().density * value);
    }

    public static void setupEdgeToEdge(Activity activity, View root, View topOverlay, View bottomShell) {
        setupEdgeToEdge(activity, root, topOverlay, bottomShell, null, new View[0]);
    }

    /**
     * Full Z-layer layout pass: floating top capsule and bottom shell follow system bar insets, the
     * API chat canvas gets top/bottom padding for the floating bars, and overlay sheets get margins
     * between the top bar and the dock. The bottom shell rises above the IME keyboard.
     */
    public static void setupEdgeToEdge(Activity activity, View root, View topOverlay, View bottomShell,
                                       View apiContainer, View... overlays) {
        if (activity == null || root == null) return;
        Window window = activity.getWindow();
        try {
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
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
                bottom = Math.max(bars.bottom, Math.max(cutout.bottom, 0));
                ime = keyboard.bottom;
                left = Math.max(bars.left, cutout.left);
                right = Math.max(bars.right, cutout.right);
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }
            if (topOverlay != null) {
                applyMargins(topOverlay, left + dp(root, SIDE_GAP_DP), top + dp(root, TOP_GAP_DP),
                        right + dp(root, SIDE_GAP_DP), -1);
            }
            int bottomInset = Math.max(bottom, ime);
            if (bottomShell != null) {
                int bottomMargin = bottomInset + dp(root, BOTTOM_GAP_DP);
                applyMargins(bottomShell, left + dp(root, SIDE_GAP_DP), -1,
                        right + dp(root, SIDE_GAP_DP), bottomMargin);
            }
            if (apiContainer != null) {
                apiContainer.setPadding(left + dp(root, SIDE_GAP_DP),
                        top + dp(root, 104),
                        right + dp(root, SIDE_GAP_DP),
                        bottomInset + dp(root, 140));
            }
            if (overlays != null) {
                for (View overlay : overlays) {
                    if (overlay == null) continue;
                    applyMargins(overlay, left + dp(root, 10), top + dp(root, 64),
                            right + dp(root, 10), bottomInset + dp(root, 136));
                }
            }
            return insets;
        });
        root.requestApplyInsets();
    }

    private static void applyMargins(View view, int left, int top, int right, int bottom) {
        if (view == null) return;
        ViewGroup.LayoutParams raw = view.getLayoutParams();
        if (!(raw instanceof ViewGroup.MarginLayoutParams)) return;
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) raw;
        boolean changed = false;
        if (left >= 0 && lp.leftMargin != left) {
            lp.leftMargin = left;
            changed = true;
        }
        if (top >= 0 && lp.topMargin != top) {
            lp.topMargin = top;
            changed = true;
        }
        if (right >= 0 && lp.rightMargin != right) {
            lp.rightMargin = right;
            changed = true;
        }
        if (bottom >= 0 && lp.bottomMargin != bottom) {
            lp.bottomMargin = bottom;
            changed = true;
        }
        if (changed) view.setLayoutParams(lp);
    }

    /** Rounded clip outline for glass surfaces (pills, sheets, thumbnails). */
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

    /** API 31+ backdrop blur via RenderEffect; API 28~30 dims the layer as a fallback. */
    public static void applyGlassBlur(View target, float radiusDp) {
        if (target == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                float radiusPx = radiusDp * target.getResources().getDisplayMetrics().density;
                target.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                        radiusPx, radiusPx, android.graphics.Shader.TileMode.CLAMP));
            } else {
                target.setAlpha(0.82f);
            }
        } catch (Exception ignored) {
        }
    }

    public static void clearGlassBlur(View target) {
        if (target == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                target.setRenderEffect(null);
            } else {
                target.setAlpha(1f);
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Squishy liquid-glass touch feedback: scales the view down while pressed and springs back on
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
