import com.way2789.aiglass.core.GeminiApiJson;
import com.way2789.aiglass.core.GeminiApiJson.Turn;
import com.way2789.aiglass.core.GeminiWebPolicy;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Host-JVM tests for v1.7 GeminiApiJson (request build, response/error parse, model ID) + WebView UA/cookie policy. */
public class GeminiApiJsonTest {

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) throws Exception {
        // ---------------- model ID validation / normalization / endpoint
        check(GeminiApiJson.isValidModelId("gemini-2.5-flash"), "flash valid");
        check(GeminiApiJson.isValidModelId("gemini-2.5-pro"), "pro valid");
        check(GeminiApiJson.isValidModelId("gemini-2.0-flash-exp"), "dash/dot/underscore valid");
        check(!GeminiApiJson.isValidModelId(null), "null invalid");
        check(!GeminiApiJson.isValidModelId(""), "empty invalid");
        check(!GeminiApiJson.isValidModelId("   "), "blank invalid");
        check(!GeminiApiJson.isValidModelId("gemini 2.5 flash"), "space invalid");
        check(!GeminiApiJson.isValidModelId("../models/gemini"), "path traversal invalid");
        check(!GeminiApiJson.isValidModelId("gemini-2.5-flash;drop"), "semicolon invalid");
        check(!GeminiApiJson.isValidModelId("models/gemini-2.5-flash"), "models/ prefix rejected before normalize");
        check(!GeminiApiJson.isValidModelId("-bad"), "leading dash invalid");

        check(GeminiApiJson.DEFAULT_MODEL_ID.equals("gemini-2.5-flash"), "default model id");
        check("gemini-2.5-flash".equals(GeminiApiJson.normalizeModelId("  models/gemini-2.5-flash  ")),
                "normalize trims + strips models/");
        check(GeminiApiJson.DEFAULT_MODEL_ID.equals(GeminiApiJson.normalizeModelId("")), "blank normalize -> default");
        check(GeminiApiJson.DEFAULT_MODEL_ID.equals(GeminiApiJson.normalizeModelId(null)), "null normalize -> default");
        check("gemini-2.5-pro".equals(GeminiApiJson.normalizeModelId("gemini-2.5-pro")), "plain id kept");

        check("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
                        .equals(GeminiApiJson.buildEndpoint("gemini-2.5-flash")),
                "endpoint flash: " + GeminiApiJson.buildEndpoint("gemini-2.5-flash"));
        check("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-pro:generateContent"
                        .equals(GeminiApiJson.buildEndpoint("models/gemini-2.5-pro")),
                "endpoint pro (models/ normalized)");
        boolean threw = false;
        try {
            GeminiApiJson.buildEndpoint("bad model id");
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw, "invalid model id throws on buildEndpoint");

        // ---------------- request JSON (system_instruction + history + inline_data + text + generation_config)
        List<Turn> history = new ArrayList<>();
        history.add(new Turn("user", "안녕"));
        history.add(new Turn("assistant", "안녕하세요!")); // assistant -> model
        history.add(new Turn("model", "무엇을 도와드릴까요?"));
        String body = GeminiApiJson.buildRequestJson("너는 안경 비서다.", history, "이 앞에 뭐가 있어?",
                "QUJDRA==");
        JSONObject root = new JSONObject(body);

        JSONObject sys = root.getJSONObject("system_instruction");
        JSONArray sysParts = (JSONArray) sys.opt("parts");
        check(sysParts.length() == 1, "system parts 1");
        check("너는 안경 비서다.".equals(sysParts.getJSONObject(0).getString("text")), "system prompt text");

        JSONArray contents = (JSONArray) root.opt("contents");
        check(contents.length() == 4, "3 history turns + current user turn = 4: " + contents.length());
        check("user".equals(contents.getJSONObject(0).getString("role")), "history 0 role user");
        check("model".equals(contents.getJSONObject(1).getString("role")), "assistant normalized to model");
        check("무엇을 도와드릴까요?".equals(
                        ((JSONArray) contents.getJSONObject(2).opt("parts")).getJSONObject(0).getString("text")),
                "history text kept");

        JSONObject current = contents.getJSONObject(3);
        check("user".equals(current.getString("role")), "current turn role user");
        JSONArray parts = (JSONArray) current.opt("parts");
        check(parts.length() == 2, "current turn has inline_data + text: " + parts.length());
        JSONObject inline = parts.getJSONObject(0).getJSONObject("inline_data");
        check("image/jpeg".equals(inline.getString("mime_type")), "inline mime image/jpeg");
        check("QUJDRA==".equals(inline.getString("data")), "inline base64 data");
        check("이 앞에 뭐가 있어?".equals(parts.getJSONObject(1).getString("text")), "current prompt text");

        JSONObject gen = root.getJSONObject("generation_config");
        check(gen.optInt("maxOutputTokens", 0) == GeminiApiJson.MAX_OUTPUT_TOKENS, "maxOutputTokens");
        Object topPObj = gen.opt("topP");
        double topP = topPObj instanceof Number ? ((Number) topPObj).doubleValue() : -1.0;
        check(Math.abs(topP - GeminiApiJson.TOP_P) < 1e-9, "topP");

        // text-only request: no inline_data, empty prompt with no image gets default prompt
        String textOnly = GeminiApiJson.buildRequestJson("", history, "질문만", null);
        JSONObject textRoot = new JSONObject(textOnly);
        check(!textRoot.has("system_instruction"), "blank system prompt omitted");
        JSONArray textContents = (JSONArray) textRoot.opt("contents");
        JSONArray lastParts = (JSONArray) textContents.getJSONObject(textContents.length() - 1).opt("parts");
        check(lastParts.length() == 1, "text-only current turn has 1 part");
        check("질문만".equals(lastParts.getJSONObject(0).getString("text")), "text-only prompt");
        check(lastParts.getJSONObject(0).opt("inline_data") == null, "no inline_data for text-only");

        String imgOnly = GeminiApiJson.buildRequestJson(null, null, "   ", "QUJDRA==");
        JSONObject imgRoot = new JSONObject(imgOnly);
        JSONArray imgContents = (JSONArray) imgRoot.opt("contents");
        check(imgContents.length() == 1, "image-only request has 1 content");
        JSONArray imgParts = (JSONArray) imgContents.getJSONObject(0).opt("parts");
        check(imgParts.length() == 2, "image-only request gets default text prompt");
        check(GeminiApiJson.DEFAULT_IMAGE_PROMPT.equals(imgParts.getJSONObject(1).getString("text")),
                "default image prompt used");

        // history cap: only the last MAX_HISTORY_TURNS (8) turns are sent
        List<Turn> longHistory = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            longHistory.add(new Turn(i % 2 == 0 ? "user" : "model", "turn-" + i));
        }
        JSONObject capped = new JSONObject(GeminiApiJson.buildRequestJson("s", longHistory, "now", null));
        JSONArray cappedContents = (JSONArray) capped.opt("contents");
        check(cappedContents.length() == GeminiApiJson.MAX_HISTORY_TURNS + 1,
                "history capped to 8 + current = 9: " + cappedContents.length());
        JSONArray firstCappedParts = (JSONArray) cappedContents.getJSONObject(0).opt("parts");
        check("turn-4".equals(firstCappedParts.getJSONObject(0).getString("text")), "oldest turns dropped");
        JSONArray lastCappedParts = (JSONArray) cappedContents.getJSONObject(8).opt("parts");
        check("now".equals(lastCappedParts.getJSONObject(0).getString("text")), "current turn appended last");

        // ---------------- response parsing
        String okResponse = "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":["
                + "{\"text\":\"앞에 \"},{\"text\":\"자동차가 있어요.\"}]},\"finishReason\":\"STOP\"}],"
                + "\"usageMetadata\":{\"totalTokenCount\":42}}";
        check("앞에 자동차가 있어요.".equals(GeminiApiJson.extractText(okResponse)), "text parts joined");

        String thoughtResponse = "{\"candidates\":[{\"content\":{\"parts\":["
                + "{\"text\":\"생각...\",\"thought\":true},{\"text\":\"최종 답\"}]}}]}";
        check("최종 답".equals(GeminiApiJson.extractText(thoughtResponse)), "thought parts skipped");

        check("".equals(GeminiApiJson.extractText("{\"candidates\":[]}")), "no candidates -> empty");
        check("".equals(GeminiApiJson.extractText("{\"candidates\":[{\"content\":{\"parts\":[]}}]}")), "no parts -> empty");
        check("".equals(GeminiApiJson.extractText("")), "empty json -> empty");
        check("".equals(GeminiApiJson.extractText(null)), "null json -> empty");
        check("".equals(GeminiApiJson.extractText("not json")), "invalid json -> empty");

        // ---------------- block reason
        String blocked = "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"},\"candidates\":[]}";
        check("SAFETY".equals(GeminiApiJson.extractBlockReason(blocked)), "promptFeedback blockReason");
        String maxTokens = "{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\",\"content\":{\"parts\":[]}}]}";
        check("MAX_TOKENS".equals(GeminiApiJson.extractBlockReason(maxTokens)), "non-STOP finishReason");
        String normal = "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":\"ok\"}]}}]}";
        check("".equals(GeminiApiJson.extractBlockReason(normal)), "STOP finishReason is not a block");
        check("".equals(GeminiApiJson.extractBlockReason(null)), "null block reason");

        // ---------------- error parsing
        String err429 = "{\"error\":{\"code\":429,\"message\":\"Resource has been exhausted\","
                + "\"status\":\"RESOURCE_EXHAUSTED\"}}";
        String e429 = GeminiApiJson.parseError(err429, 429);
        check(e429.contains("429") && e429.contains("Resource has been exhausted")
                && e429.contains("RESOURCE_EXHAUSTED"), "429 parsed: " + e429);

        String err400 = "{\"error\":{\"code\":400,\"message\":\"API key not valid. Please pass a valid API key.\","
                + "\"status\":\"INVALID_ARGUMENT\"}}";
        String e400 = GeminiApiJson.parseError(err400, 400);
        check(e400.contains("400") && e400.contains("API key not valid"), "400 parsed: " + e400);

        String err404 = "{\"error\":{\"code\":404,\"message\":\"models/nope is not found\",\"status\":\"NOT_FOUND\"}}";
        String e404 = GeminiApiJson.parseError(err404, 404);
        check(e404.contains("404") && e404.contains("models/nope is not found"), "404 parsed: " + e404);

        String e403 = GeminiApiJson.parseError("{\"error\":{\"message\":\"Permission denied\"}}", 403);
        check(e403.contains("403") && e403.contains("Permission denied"), "403 parsed: " + e403);

        String e500 = GeminiApiJson.parseError("<html>server error</html>", 500);
        check(e500.contains("500"), "500 non-json fallback: " + e500);

        String eBodyCode = GeminiApiJson.parseError("{\"error\":{\"code\":429,\"message\":\"quota\"}}", 0);
        check(eBodyCode.contains("429"), "body code used when http code missing: " + eBodyCode);

        String eNull = GeminiApiJson.parseError(null, 503);
        check(eNull.contains("503"), "null body with code: " + eNull);

        // ---------------- latency badge text
        check("1.1s".equals(GeminiApiJson.formatLatencyMs(1100)), "1100ms -> 1.1s");
        check("0.0s".equals(GeminiApiJson.formatLatencyMs(-5)), "negative clamped");
        check("12.3s".equals(GeminiApiJson.formatLatencyMs(12345)), "12345ms -> 12.3s");

        // ---------------- v1.7 GeminiWebPolicy (UA sanitize / desktop UA / login cookie / landing page)
        String wvUa = "Mozilla/5.0 (Linux; Android 14; SM-S918N Build/UP1A; wv) AppleWebKit/537.36"
                + " (KHTML, like Gecko) Version/4.0 Chrome/126.0.6478.122 Mobile Safari/537.36";
        String cleanUa = GeminiWebPolicy.sanitizeUserAgent(wvUa);
        check(!cleanUa.contains("; wv") && !cleanUa.contains(" wv"), "wv token stripped: " + cleanUa);
        check(!cleanUa.contains("Version/"), "Version token stripped: " + cleanUa);
        check(cleanUa.contains("Chrome/126.0.6478.122"), "real Chromium version kept: " + cleanUa);
        check(cleanUa.contains("Mobile Safari/537.36"), "mobile safari kept: " + cleanUa);
        check(!cleanUa.contains("; )") && !cleanUa.contains(";)"), "no dangling semicolon: " + cleanUa);
        check(GeminiWebPolicy.sanitizeUserAgent(cleanUa).equals(cleanUa), "sanitize idempotent");
        check(cleanUa.equals(GeminiWebPolicy.sanitizeUserAgent(wvUa)), "deterministic");
        check(GeminiWebPolicy.DEFAULT_MOBILE_UA.equals(GeminiWebPolicy.sanitizeUserAgent(null)), "null UA fallback");
        check(GeminiWebPolicy.DEFAULT_MOBILE_UA.equals(GeminiWebPolicy.sanitizeUserAgent("  ")), "blank UA fallback");

        String desktop = GeminiWebPolicy.desktopUserAgentFrom(wvUa);
        check(desktop.contains("(X11; Linux x86_64)"), "desktop platform token: " + desktop);
        check(!desktop.contains("Android") && !desktop.contains("Mobile"), "no android/mobile in desktop UA: " + desktop);
        check(desktop.contains("Chrome/126.0.6478.122"), "desktop keeps Chromium version");
        check(GeminiWebPolicy.desktopUserAgentFrom(desktop).equals(desktop), "desktop UA idempotent");
        check(GeminiWebPolicy.DEFAULT_DESKTOP_UA.equals(GeminiWebPolicy.desktopUserAgentFrom(null)), "null -> default desktop");

        check(GeminiWebPolicy.isGoogleHost("https://accounts.google.com/ServiceLogin"), "accounts.google.com");
        check(GeminiWebPolicy.isGoogleHost("https://consent.google.com/ml?continue=x"), "consent.google.com");
        check(GeminiWebPolicy.isGoogleHost("https://gemini.google.com/app"), "gemini.google.com");
        check(!GeminiWebPolicy.isGoogleHost("https://evilgoogle.com/"), "spoof not google");
        check(!GeminiWebPolicy.isGoogleHost("intent://gemini.google.com/#Intent;end"), "intent not google host");
        check(!GeminiWebPolicy.isGoogleHost(null), "null not google host");

        check(GeminiWebPolicy.isLoginUrl("https://accounts.google.com/v3/signin/identifier"), "login url");
        check(GeminiWebPolicy.isLoginUrl("https://accounts.google.com/ServiceLogin?continue=x"), "servicelogin url");
        check(!GeminiWebPolicy.isLoginUrl("https://gemini.google.com/app"), "app not login url");

        check(GeminiWebPolicy.isGeminiLandingUrl("https://gemini.google.com/"), "gemini home is landing");
        check(GeminiWebPolicy.isGeminiLandingUrl("https://gemini.google.com/about"), "about is landing");
        check(GeminiWebPolicy.isGeminiLandingUrl("https://gemini.google.com/u/0/about"), "account about is landing");
        check(!GeminiWebPolicy.isGeminiLandingUrl("https://gemini.google.com/app"), "app is not landing");
        check(!GeminiWebPolicy.isGeminiLandingUrl("https://gemini.google.com/u/0/app"), "u/0/app not landing");
        check(!GeminiWebPolicy.isGeminiLandingUrl("https://accounts.google.com/"), "accounts not landing");

        check(GeminiWebPolicy.hasSessionCookie("NID=abc; SID=xyz; HSID=1"), "SID cookie detected");
        check(GeminiWebPolicy.hasSessionCookie("__Secure-1PSID=abc; NID=1"), "__Secure-1PSID detected");
        check(GeminiWebPolicy.hasSessionCookie("__Secure-3PSID=abc"), "__Secure-3PSID detected");
        check(!GeminiWebPolicy.hasSessionCookie("HSID=1; APISID=2; SAPISID=3"), "HSID/APISID are not session");
        check(!GeminiWebPolicy.hasSessionCookie("MY_SID=1"), "SID must be a cookie name at boundary");
        check(!GeminiWebPolicy.hasSessionCookie(""), "empty cookie header");
        check(!GeminiWebPolicy.hasSessionCookie(null), "null cookie header");

        check(GeminiWebPolicy.shouldPromptLogin(null, "https://gemini.google.com/"), "no cookie -> prompt");
        check(GeminiWebPolicy.shouldPromptLogin("NID=1", "https://gemini.google.com/app"), "no session cookie -> prompt");
        check(!GeminiWebPolicy.shouldPromptLogin("SID=1", "https://gemini.google.com/app"), "logged in app -> no prompt");
        check(GeminiWebPolicy.shouldPromptLogin("SID=1", "https://gemini.google.com/about"), "landing even with cookie -> prompt");
        check(!GeminiWebPolicy.shouldPromptLogin("NID=1", "https://accounts.google.com/ServiceLogin?continue=x"),
                "never prompt while on login flow");
        check(GeminiWebPolicy.LOGIN_URL.equals(
                        "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fgemini.google.com%2Fapp"),
                "LOGIN_URL exact");

        System.out.println("GeminiApiJsonTest OK");
    }
}
