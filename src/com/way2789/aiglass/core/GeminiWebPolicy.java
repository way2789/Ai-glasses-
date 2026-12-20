package com.way2789.aiglass.core;

import java.util.Locale;

/**
 * Pure-Java navigation policy for the in-app Gemini WebView (no android.* imports, host-JVM testable).
 *
 * v1.2 keeps every Gemini action inside the app:
 *  - http:// and https:// pages (Google login, gemini.google.com) load inside the WebView;
 *  - every non-HTTP(S) scheme (intent://, market://, bard://, mailto:, ...) is blocked so the
 *    WebView can never hand off to an external app or browser.
 */
public final class GeminiWebPolicy {

    public static final String GEMINI_WEB_URL = "https://gemini.google.com/app";
    public static final String GEMINI_HOST = "gemini.google.com";

    private GeminiWebPolicy() {
    }

    /** True only for pages that should load inside the in-app WebView. */
    public static boolean isAllowedInWebView(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase(Locale.ROOT);
        if (u.isEmpty()) return false;
        return u.startsWith("https://") || u.startsWith("http://") || u.startsWith("about:blank");
    }

    /** True for external-app / deep-link schemes that must be blocked (return true in shouldOverrideUrlLoading). */
    public static boolean isBlockedExternalScheme(String url) {
        if (url == null) return false;
        String u = url.trim();
        if (u.isEmpty()) return false;
        return !isAllowedInWebView(u);
    }

    /** True when the URL is a Gemini web page where prompts can be typed. */
    public static boolean isGeminiWebUrl(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase(Locale.ROOT);
        if (!u.startsWith("https://")) return false;
        String host = hostOf(u);
        return host != null && (host.equals(GEMINI_HOST) || host.endsWith("." + GEMINI_HOST));
    }

    static String hostOf(String url) {
        if (url == null) return null;
        int scheme = url.indexOf("://");
        if (scheme < 0) return null;
        int start = scheme + 3;
        int end = url.length();
        for (int i = start; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        String authority = url.substring(start, end);
        int at = authority.lastIndexOf('@');
        if (at >= 0) authority = authority.substring(at + 1);
        int colon = authority.indexOf(':');
        if (colon >= 0) authority = authority.substring(0, colon);
        return authority.isEmpty() ? null : authority;
    }
}
