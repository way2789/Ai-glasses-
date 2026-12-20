package com.way2789.aiglass.core;

import java.util.Locale;

/**
 * v1.3 pure-Java voice command router (no android.* imports, host-JVM testable).
 *
 * Recognized speech is never thrown away: anything that does not match a local keyword command
 * falls through to {@link Kind#GENERAL_GEMINI} and is sent verbatim to the resident in-app Gemini.
 *
 *  - REMEMBER       : "기억해 ...", "메모 ..."                 -> MemoryStore + TTS
 *  - TRANSLATE      : "번역...", "영어로...", "일본어로...", "무슨 뜻..." -> Gemini translate prompt
 *  - RECOGNIZE      : "글자...", "읽어줘...", "사물..."        -> Gemini OCR/object prompt
 *  - DESCRIBE       : "앞에 뭐...", "설명해...", "보여..."     -> Gemini describe prompt
 *  - ROUTINE        : "루틴 ...", "... 실행" (v1.4)       -> matching saved routine executed
 *  - GENERAL_GEMINI : anything else -> the full utterance is sent to the resident Gemini as-is
 */
public final class VoiceCommandRouter {

    public enum Kind {
        REMEMBER,
        DESCRIBE,
        TRANSLATE,
        RECOGNIZE,
        ROUTINE,
        GENERAL_GEMINI
    }

    public static final String TARGET_KOREAN = "한국어";
    public static final String TARGET_ENGLISH = "영어";
    public static final String TARGET_JAPANESE = "일본어";
    public static final String TARGET_CHINESE = "중국어";

    private static final String[] REMEMBER_STRIPS = {
            "기억해줘", "기억해 줘", "기억 저장해줘", "기억 저장해 줘", "기억 저장해",
            "기억 저장", "기억시켜줘", "기억시켜", "기억해", "메모해줘", "메모해 줘",
            "메모해", "메모:"
    };

    private static final String[] TRANSLATE_STRIPS = {
            "번역해줘", "번역해 줘", "번역", "영어로", "일본어로", "중국어로", "한국어로",
            "무슨 뜻이야", "무슨 뜻이지", "무슨 뜻", "뜻이 뭐야", "뭐라고", "해석해줘", "해석해"
    };

    private VoiceCommandRouter() {
    }

    public static Kind parseKind(String rawText) {
        if (rawText == null) return Kind.GENERAL_GEMINI;
        String t = rawText.trim();
        if (t.isEmpty()) return Kind.GENERAL_GEMINI;
        String lower = t.toLowerCase(Locale.ROOT);

        // v1.4: "루틴 ..." 또는 "... 실행" 발화 → 루틴 실행 (매칭 실패 시 호출 측에서 GENERAL_GEMINI로 폴백)
        if (RoutineLogic.isRoutineUtterance(t)) {
            return Kind.ROUTINE;
        }
        if (containsAny(lower, "기억해", "기억 저장", "기억시켜", "메모해") || lower.startsWith("메모")) {
            return Kind.REMEMBER;
        }
        if (containsAny(lower, "번역", "영어로", "일본어로", "중국어로", "한국어로",
                "무슨 뜻", "뜻이 뭐", "뭐라고", "해석해")) {
            return Kind.TRANSLATE;
        }
        if (containsAny(lower, "글자", "읽어줘", "읽어 줘", "사물", "적혀")) {
            return Kind.RECOGNIZE;
        }
        if (containsAny(lower, "앞에", "앞 상황", "설명해", "설명", "보여줘", "보여 줘",
                "뭐야", "뭐가 있", "뭐 있")) {
            return Kind.DESCRIBE;
        }
        return Kind.GENERAL_GEMINI;
    }

    /** "기억해 오후 3시 약속" -> "오후 3시 약속" */
    public static String rememberPayload(String rawText) {
        if (rawText == null) return "";
        String s = rawText.trim();
        for (String k : REMEMBER_STRIPS) {
            s = s.replace(k, " ");
        }
        s = s.replace("메모", " ");
        s = s.replaceAll("[\\s:,]+", " ").trim();
        return s;
    }

    /** "이거 영어로 번역해줘" -> "이거" (번역 키워드를 제거한 발화 본문) */
    public static String translateContent(String rawText) {
        if (rawText == null) return "";
        String s = rawText.trim();
        for (String k : TRANSLATE_STRIPS) {
            s = s.replace(k, " ");
        }
        s = s.replaceAll("^[\\s:,.-]+|[\\s:,.-]+$", "");
        s = s.replaceAll("\\s+", " ").trim();
        return s;
    }

    /** 번역 목표 언어. "영어로/일본어로/중국어로"가 없으면 기본 한국어. */
    public static String translateTargetLanguage(String rawText) {
        if (rawText == null) return TARGET_KOREAN;
        String t = rawText.toLowerCase(Locale.ROOT);
        if (t.contains("영어로") || t.contains("영어")) return TARGET_ENGLISH;
        if (t.contains("일본어로") || t.contains("일본어")) return TARGET_JAPANESE;
        if (t.contains("중국어로") || t.contains("중국어")) return TARGET_CHINESE;
        return TARGET_KOREAN;
    }

    /**
     * Translation prompt sent to the resident Gemini.
     * With a photo: translate the text inside the latest photo (target language respected).
     * Without a photo: translate the spoken sentence itself.
     */
    public static String translatePrompt(String rawText, boolean hasPhoto) {
        String text = rawText == null ? "" : rawText.trim();
        String target = translateTargetLanguage(text);
        if (hasPhoto) {
            return "이 사진 속 글자를 자연스러운 " + target + "로 번역해 줘. 원문 핵심도 같이 보여 줘.";
        }
        String content = translateContent(text);
        if (content.isEmpty()) content = text;
        return "다음 문장을 자연스러운 " + target + "로 번역해 줘. 원문도 함께 보여 줘: " + content;
    }

    /** Free-form utterance: sent verbatim to the resident Gemini. */
    public static String generalPrompt(String rawText) {
        return rawText == null ? "" : rawText.trim();
    }

    /** v1.4: "루틴 아침 브리핑 실행" -> "아침 브리핑" (찾을 루틴 이름) */
    public static String routineQuery(String rawText) {
        return RoutineLogic.routineQuery(rawText);
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }
}
