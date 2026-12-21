package com.way2789.aiglass;

import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;

import com.way2789.aiglass.core.GeminiWebPolicy;

/**
 * v1.7: GeminiWebConfigurator strategy (from the Gemini 3.1 Pro architecture discussion).
 *
 * Fixes the "Gemini keeps showing the intro / landing page instead of /app" problem:
 *  - keep the device WebView's real Chromium version, strip only "; wv" and "Version/x.x";
 *  - optional desktop UA mode "(X11; Linux x86_64)";
 *  - accept first- and third-party cookies for the WebView and flush them on page finish / pause;
 *  - inspect SID= / __Secure-1PSID= session cookies to drive the "로그인 필요 → 바로 로그인" badge.
 */
public final class GeminiWebConfigurator {

    private static String originalDeviceUa;

    private GeminiWebConfigurator() {
    }

    /** Remember the untouched device WebView UA before any override (so toggling desktop mode is reversible). */
    public static void captureDeviceUserAgent(WebView webView) {
        if (webView == null) return;
        try {
            String ua = webView.getSettings().getUserAgentString();
            if (ua != null && !ua.trim().isEmpty()) originalDeviceUa = ua.trim();
        } catch (Exception ignored) {
        }
    }

    public static void applyUserAgent(WebView webView, boolean desktopMode) {
        if (webView == null) return;
        try {
            WebSettings settings = webView.getSettings();
            if (originalDeviceUa == null) originalDeviceUa = settings.getUserAgentString();
            String mobile = GeminiWebPolicy.sanitizeUserAgent(originalDeviceUa);
            settings.setUserAgentString(desktopMode
                    ? GeminiWebPolicy.desktopUserAgentFrom(mobile) : mobile);
        } catch (Exception ignored) {
        }
    }

    public static void enableCookies(WebView webView) {
        try {
            CookieManager cookieManager = CookieManager.getInstance();
            cookieManager.setAcceptCookie(true);
            cookieManager.setAcceptThirdPartyCookies(webView, true);
            cookieManager.flush();
        } catch (Exception ignored) {
        }
    }

    public static void flushCookies() {
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {
        }
    }

    /** True when the WebView cookie jar holds a Google session cookie (SID= / __Secure-1PSID=). */
    public static boolean hasGoogleSessionCookie() {
        try {
            String cookies = CookieManager.getInstance().getCookie("https://gemini.google.com");
            return GeminiWebPolicy.hasSessionCookie(cookies);
        } catch (Exception e) {
            return false;
        }
    }

    public static void reset() {
        originalDeviceUa = null;
    }
}
