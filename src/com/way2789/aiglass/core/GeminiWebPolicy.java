package com.way2789.aiglass.core;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pure-Java navigation policy for the in-app Gemini WebView (no android.* imports, host-JVM testable).
 *
 * v1.2 keeps every Gemini action inside the app:
 *  - http:// and https:// pages (Google login, gemini.google.com) load inside the WebView;
 *  - every non-Google-HTTP(S) scheme (intent://, market://, bard://, mailto:, ...) is blocked so the
 *    WebView can never hand off to an external app or browser.
 *
 * v1.7 adds the GeminiWebConfigurator strategy (Gemini 3.1 Pro discussion, 2026-12-21):
 *  - sanitizeUserAgent(): keep the device's real Chromium version but strip "; wv" and "Version/x.x"
 *    tokens so Google's auth servers do not classify the WebView as a disallowed embedded browser;
 *  - desktopUserAgentFrom(): optional desktop UA mode "(X11; Linux x86_64)";
 *  - isGoogleHost() / isLoginUrl() / isGeminiLandingUrl(): Google auth hosts always stay inside the
 *    WebView, and the Gemini landing page ("/about" or unauthenticated "/" home) is detected so the
 *    UI can show the "로그인 필요 → 바로 로그인" badge;
 *  - hasSessionCookie() / shouldPromptLogin(): check SID= / __Secure-1PSID= cookies.
 */
public final class GeminiWebPolicy {

    public static final String GEMINI_WEB_URL = "https://gemini.google.com/app";
    public static final String GEMINI_HOST = "gemini.google.com";
    public static final String LOGIN_URL =
            "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fgemini.google.com%2Fapp";
    public static final String DEFAULT_MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36"
                    + " (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36";
    public static final String DEFAULT_DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36"
                    + " (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";

    private static final Pattern WV_TOKEN = Pattern.compile(";\\s*wv\\b");
    private static final Pattern WV_BEFORE_PAREN = Pattern.compile("\\s+wv\\b(?=\\))");
    private static final Pattern VERSION_TOKEN = Pattern.compile("\\bVersion/\\d+(?:\\.\\d+)*\\s*");
    private static final Pattern TRAILING_SEMICOLON = Pattern.compile(";\\s*\\)");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s{2,}");
    private static final Pattern ANDROID_PLATFORM = Pattern.compile("\\(Linux; Android [^)]*\\)");
    private static final Pattern MOBILE_TOKEN = Pattern.compile("\\s+Mobile\\b");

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

    /**
     * v1.7: Google hosts (accounts.google.com / consent.google.com / gemini.google.com ...) must
     * always load inside the app WebView so the login cookies accumulate in the WebView jar.
     */
    public static boolean isGoogleHost(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase(Locale.ROOT);
        if (!u.startsWith("https://") && !u.startsWith("http://")) return false;
        String host = hostOf(u);
        if (host == null) return false;
        return host.equals("google.com") || host.endsWith(".google.com")
                || host.equals("google.co.kr") || host.endsWith(".google.co.kr")
                || host.endsWith(".googleusercontent.com")
                || host.endsWith(".gstatic.com")
                || host.endsWith(".googleapis.com");
    }

    /** True for Google sign-in / consent screens. */
    public static boolean isLoginUrl(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase(Locale.ROOT);
        String host = hostOf(u);
        if (host == null) return false;
        if (host.equals("accounts.google.com") || host.equals("consent.google.com")
                || host.equals("myaccount.google.com")) {
            return true;
        }
        return u.contains("/servicelogin") || u.contains("/signin");
    }

    /**
     * v1.7: the Gemini landing / intro page ("/about", or the bare gemini.google.com home that the
     * unauthenticated WebView keeps landing on) instead of the "/app" chat shell.
     */
    public static boolean isGeminiLandingUrl(String url) {
        if (!isGeminiWebUrl(url)) return false;
        String path = pathOf(url.trim().toLowerCase(Locale.ROOT));
        if (path.isEmpty() || path.equals("/")) return true;
        return path.equals("/about") || path.contains("/about");
    }

    /**
     * v1.7: keep the real device WebView Chromium version but strip the "; wv" marker and the
     * "Version/x.x" token so Google does not treat the WebView as an unsupported embedded browser.
     */
    public static String sanitizeUserAgent(String rawUa) {
        if (rawUa == null) return DEFAULT_MOBILE_UA;
        String ua = rawUa.trim();
        if (ua.isEmpty() || !ua.startsWith("Mozilla/5.0")) return DEFAULT_MOBILE_UA;
        ua = WV_TOKEN.matcher(ua).replaceAll("");
        ua = WV_BEFORE_PAREN.matcher(ua).replaceAll("");
        ua = VERSION_TOKEN.matcher(ua).replaceAll("");
        ua = TRAILING_SEMICOLON.matcher(ua).replaceAll(")");
        ua = MULTI_SPACE.matcher(ua).replaceAll(" ");
        return ua.trim();
    }

    /**
     * v1.7: desktop UA mode — "(X11; Linux x86_64)" platform token, no "Mobile" token, while keeping
     * the device's Chromium version.
     */
    public static String desktopUserAgentFrom(String mobileUa) {
        String ua = sanitizeUserAgent(mobileUa);
        ua = ANDROID_PLATFORM.matcher(ua).replaceAll("(X11; Linux x86_64)");
        ua = MOBILE_TOKEN.matcher(ua).replaceAll("");
        ua = MULTI_SPACE.matcher(ua).replaceAll(" ");
        if (!ua.contains("(X11; Linux x86_64)")) return DEFAULT_DESKTOP_UA;
        return ua.trim();
    }

    /** v1.7: true if the Cookie header carries a Google session cookie (SID= / __Secure-1PSID=). */
    public static boolean hasSessionCookie(String cookieHeader) {
        if (cookieHeader == null || cookieHeader.isEmpty()) return false;
        return containsCookie(cookieHeader, "SID")
                || containsCookie(cookieHeader, "__Secure-1PSID")
                || containsCookie(cookieHeader, "__Secure-3PSID");
    }

    /**
     * v1.7: show the "로그인 필요 → 바로 로그인" badge when there is no Google session cookie or the
     * WebView landed on the Gemini intro/landing page. Never while the user is already on the
     * Google sign-in flow.
     */
    public static boolean shouldPromptLogin(String cookieHeader, String url) {
        if (isLoginUrl(url)) return false;
        if (!hasSessionCookie(cookieHeader)) return true;
        return isGeminiLandingUrl(url);
    }

    private static boolean containsCookie(String header, String name) {
        String token = name + "=";
        int idx = 0;
        while ((idx = header.indexOf(token, idx)) >= 0) {
            if (idx == 0) return true;
            char before = header.charAt(idx - 1);
            if (before == ' ' || before == ';') return true;
            idx += token.length();
        }
        return false;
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

    static String pathOf(String url) {
        if (url == null) return "";
        int scheme = url.indexOf("://");
        if (scheme < 0) return "";
        int start = scheme + 3;
        int pathStart = -1;
        for (int i = start; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '/') {
                pathStart = i;
                break;
            }
            if (c == '?' || c == '#') return "";
        }
        if (pathStart < 0) return "";
        int pathEnd = url.length();
        for (int i = pathStart; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '?' || c == '#') {
                pathEnd = i;
                break;
            }
        }
        return url.substring(pathStart, pathEnd);
    }
}
