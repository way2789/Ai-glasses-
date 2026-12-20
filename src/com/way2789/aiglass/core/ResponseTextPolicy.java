package com.way2789.aiglass.core;

import java.util.Locale;

/**
 * v1.3 helpers for reading Gemini web responses aloud (pure Java, host-JVM testable).
 *
 * The response MutationObserver injects the latest stable Gemini answer into Android over
 * @JavascriptInterface. Before speaking it we de-duplicate identical responses, discard echoes of
 * the user's own prompt, and strip markup so TTS reads natural prose.
 */
public final class ResponseTextPolicy {

    public static final int MAX_SPEECH_CHARS = 1200;

    private ResponseTextPolicy() {
    }

    /** Lowercase, punctuation-free, whitespace-collapsed form used for comparisons. */
    public static String normalizeForCompare(String text) {
        if (text == null) return "";
        String s = text.toLowerCase(Locale.ROOT);
        s = s.replaceAll("[\\s\\p{Punct}]+", " ");
        return s.trim();
    }

    public static boolean isSameResponse(String candidate, String previous) {
        String a = normalizeForCompare(candidate);
        String b = normalizeForCompare(previous);
        return !a.isEmpty() && a.equals(b);
    }

    /**
     * True when the candidate looks like the user's prompt echoed back rather than a model answer.
     * Model-response selectors should already exclude user bubbles; this is a second guard.
     */
    public static boolean isUserEcho(String response, String lastPrompt) {
        String nr = normalizeForCompare(response);
        String np = normalizeForCompare(lastPrompt);
        if (nr.isEmpty() || np.isEmpty()) return false;
        if (nr.equals(np)) return true;
        return nr.startsWith(np) && nr.length() <= np.length() + 12;
    }

    /** Strip markdown markup and code fences so TTS reads natural sentences. */
    public static String cleanForSpeech(String text) {
        if (text == null) return "";
        String s = text;
        s = s.replaceAll("```[a-zA-Z0-9]*", " ");
        s = s.replace("```", " ");
        s = s.replaceAll("!\\[[^\\]]*\\]\\([^)]*\\)", " ");
        s = s.replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1");
        s = s.replaceAll("(?m)^\\s{0,3}#{1,6}\\s*", "");
        s = s.replaceAll("(?m)^\\s*[*\\-•]\\s+", "");
        s = s.replaceAll("[*_`>#|]+", " ");
        s = s.replaceAll("\\s+", " ").trim();
        if (s.length() > MAX_SPEECH_CHARS) {
            s = s.substring(0, MAX_SPEECH_CHARS) + "…";
        }
        return s;
    }
}
