import com.way2789.aiglass.core.GeminiWebPolicy;

/** Host-JVM tests for GeminiWebPolicy (v1.2 in-app Gemini navigation policy). */
public class GeminiWebPolicyTest {

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) {
        // Blocked external-app / deep-link schemes (must never leave the app)
        String[] blocked = {
                "intent://gemini.google.com/#Intent;scheme=https;package=com.google.android.apps.bard;end",
                "intent://open/#Intent;scheme=myapp;end",
                "market://details?id=com.google.android.apps.bard",
                "bard://chat",
                "googlechrome://navigate?url=https://gemini.google.com",
                "mailto:someone@example.com",
                "tel:+821012345678",
                "kakaotalk://web/openExternal?url=https://example.com",
                "data:text/html,<h1>hi</h1>",
                "file:///sdcard/test.html",
                "javascript:alert(1)"
        };
        for (String u : blocked) {
            check(!GeminiWebPolicy.isAllowedInWebView(u), "should NOT be allowed in WebView: " + u);
            check(GeminiWebPolicy.isBlockedExternalScheme(u), "should be blocked: " + u);
        }

        // Allowed in-WebView pages
        String[] allowed = {
                "https://gemini.google.com/app",
                "http://example.com/page",
                "HTTPS://GEMINI.GOOGLE.COM/app",
                "https://accounts.google.com/v3/signin/identifier?continue=https://gemini.google.com",
                "about:blank"
        };
        for (String u : allowed) {
            check(GeminiWebPolicy.isAllowedInWebView(u), "should be allowed in WebView: " + u);
            check(!GeminiWebPolicy.isBlockedExternalScheme(u), "should NOT be blocked: " + u);
        }

        check(!GeminiWebPolicy.isAllowedInWebView(null), "null URL not allowed");
        check(!GeminiWebPolicy.isAllowedInWebView(""), "empty URL not allowed");
        check(!GeminiWebPolicy.isBlockedExternalScheme(null), "null URL not a blocked scheme");

        // Gemini page detection (where prompts can be typed)
        check(GeminiWebPolicy.isGeminiWebUrl("https://gemini.google.com/app"), "gemini app url");
        check(GeminiWebPolicy.isGeminiWebUrl("https://gemini.google.com/u/0/app"), "gemini account url");
        check(GeminiWebPolicy.isGeminiWebUrl("https://www.gemini.google.com/app"), "gemini subdomain");
        check(!GeminiWebPolicy.isGeminiWebUrl("https://accounts.google.com/v3/signin"), "login page is not gemini app");
        check(!GeminiWebPolicy.isGeminiWebUrl("http://gemini.google.com/app"), "http gemini not treated as ready https page");
        check(!GeminiWebPolicy.isGeminiWebUrl("https://evilgemini.google.com/app"), "suffix spoof rejected");
        check(!GeminiWebPolicy.isGeminiWebUrl(null), "null url not gemini");
        check(GeminiWebPolicy.GEMINI_WEB_URL.equals("https://gemini.google.com/app"), "web url constant");

        System.out.println("GeminiWebPolicyTest OK (" + blocked.length + " blocked, " + allowed.length + " allowed)");
    }
}
