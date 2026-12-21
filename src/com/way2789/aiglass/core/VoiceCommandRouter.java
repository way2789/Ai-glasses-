package com.way2789.aiglass.core;

import java.util.ArrayList;
import java.util.List;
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

    // v1.5 실시간 연속 번역(동시통역) 모드
    public static final String LIVE_MODE_KO_EN = "한국어↔영어";
    public static final String LIVE_MODE_KO_JA = "한국어↔일본어";
    public static final String LIVE_MODE_AUTO_KO = "자동→한국어";
    public static final String LIVE_MODE_DEFAULT = LIVE_MODE_KO_EN;
    private static final String[] LIVE_MODES = {LIVE_MODE_KO_EN, LIVE_MODE_KO_JA, LIVE_MODE_AUTO_KO};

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

    // ------------------------------------------------------------------ v1.5 실시간 연속 번역

    /** 실시간 번역 모드 목록: 한국어↔영어 / 한국어↔일본어 / 자동→한국어 */
    public static List<String> liveTranslateModes() {
        List<String> modes = new ArrayList<>();
        for (String mode : LIVE_MODES) modes.add(mode);
        return modes;
    }

    public static String normalizeLiveMode(String mode) {
        if (mode == null) return LIVE_MODE_DEFAULT;
        String m = mode.trim();
        for (String known : LIVE_MODES) {
            if (known.equals(m)) return known;
        }
        return LIVE_MODE_DEFAULT;
    }

    /** 토글/버튼으로 모드 순환: 한국어↔영어 -> 한국어↔일본어 -> 자동→한국어 -> 한국어↔영어 */
    public static String nextLiveMode(String current) {
        String cur = normalizeLiveMode(current);
        for (int i = 0; i < LIVE_MODES.length; i++) {
            if (LIVE_MODES[i].equals(cur)) return LIVE_MODES[(i + 1) % LIVE_MODES.length];
        }
        return LIVE_MODE_DEFAULT;
    }

    /** 발화에 한글 음절/자모가 들어 있는지 (들어오는 말의 언어 판별용). */
    public static boolean containsHangul(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= 0xAC00 && c <= 0xD7A3) || (c >= 0x1100 && c <= 0x11FF) || (c >= 0x3130 && c <= 0x318F)) {
                return true;
            }
        }
        return false;
    }

    /** 발화에 일본어 가나(ひらがな/カタカナ)가 들어 있는지 */
    public static boolean containsJapaneseKana(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x3040 && c <= 0x30FF) return true;
        }
        return false;
    }

    /**
     * 실시간 번역 목표 언어.
     *  - 한국어↔영어   : 들린 말이 한글이면 영어, 아니면 한국어
     *  - 한국어↔일본어 : 들린 말이 한글이면 일본어, 아니면 한국어
     *  - 자동→한국어   : 항상 한국어
     */
    public static String liveTranslateTarget(String heardText, String mode) {
        String m = normalizeLiveMode(mode);
        if (LIVE_MODE_AUTO_KO.equals(m)) return TARGET_KOREAN;
        boolean korean = containsHangul(heardText);
        if (LIVE_MODE_KO_JA.equals(m)) return korean ? TARGET_JAPANESE : TARGET_KOREAN;
        return korean ? TARGET_ENGLISH : TARGET_KOREAN;
    }

    /**
     * 실시간 번역 전용 프롬프트(번역문만 짧게).
     * "다음 문장을 자연스러운 [목표언어]로만 짧게 번역해 줘(설명 없이 번역문만): ..."
     */
    public static String liveTranslatePrompt(String heardText, String mode) {
        String text = heardText == null ? "" : heardText.trim();
        if (text.isEmpty()) return "";
        String target = liveTranslateTarget(text, mode);
        return "다음 문장을 자연스러운 " + target + "로만 짧게 번역해 줘(설명 없이 번역문만): " + text;
    }

    /** 자막 카드/TTS에 표시할 번역문만 정리한다(마크다운·"번역:" 머리말·따옴표 제거). */
    public static String cleanTranslationResult(String response) {
        String s = ResponseTextPolicy.cleanForSpeech(response);
        if (s.isEmpty()) return "";
        s = s.replaceFirst("^(?:번역(?:\\s*(?:문|결과))?|Translation)(?:\\s*[:：\\-]\\s*|\\s+)", "");
        s = s.replaceAll("^[\\\"'“”‘’]+|[\\\"'“”‘’]+$", "");
        return s.trim();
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
