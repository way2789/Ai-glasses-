import com.way2789.aiglass.core.VoiceCommandRouter;

import java.util.List;

/** Host-JVM tests for v1.5 real-time continuous translation helpers (VoiceCommandRouter). */
public class LiveTranslateLogicTest {

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) {
        // ---------------- mode list & cycling
        List<String> modes = VoiceCommandRouter.liveTranslateModes();
        check(modes.size() == 3, "3 live translate modes");
        check("한국어↔영어".equals(modes.get(0)), "mode 0: " + modes.get(0));
        check("한국어↔일본어".equals(modes.get(1)), "mode 1: " + modes.get(1));
        check("자동→한국어".equals(modes.get(2)), "mode 2: " + modes.get(2));

        check(VoiceCommandRouter.normalizeLiveMode(null).equals("한국어↔영어"), "null -> default");
        check(VoiceCommandRouter.normalizeLiveMode("이상한값").equals("한국어↔영어"), "unknown -> default");
        check(VoiceCommandRouter.normalizeLiveMode(" 자동→한국어 ").equals("자동→한국어"), "trim keeps known mode");

        check(VoiceCommandRouter.nextLiveMode("한국어↔영어").equals("한국어↔일본어"), "next 1");
        check(VoiceCommandRouter.nextLiveMode("한국어↔일본어").equals("자동→한국어"), "next 2");
        check(VoiceCommandRouter.nextLiveMode("자동→한국어").equals("한국어↔영어"), "next wraps");
        check(VoiceCommandRouter.nextLiveMode(null).equals("한국어↔일본어"), "next from default");

        // ---------------- language detection
        check(VoiceCommandRouter.containsHangul("안녕하세요"), "korean detected");
        check(VoiceCommandRouter.containsHangul("Hello 안녕"), "mixed korean detected");
        check(!VoiceCommandRouter.containsHangul("Hello world"), "english is not korean");
        check(!VoiceCommandRouter.containsHangul("こんにちは"), "japanese is not korean");
        check(!VoiceCommandRouter.containsHangul(null), "null has no hangul");
        check(VoiceCommandRouter.containsJapaneseKana("こんにちは"), "hiragana detected");
        check(VoiceCommandRouter.containsJapaneseKana("カタカナ"), "katakana detected");
        check(!VoiceCommandRouter.containsJapaneseKana("안녕"), "korean is not kana");

        // ---------------- target language per mode
        check(VoiceCommandRouter.liveTranslateTarget("안녕하세요", "한국어↔영어").equals("영어"), "ko->en");
        check(VoiceCommandRouter.liveTranslateTarget("Hello there", "한국어↔영어").equals("한국어"), "en->ko");
        check(VoiceCommandRouter.liveTranslateTarget("안녕하세요", "한국어↔일본어").equals("일본어"), "ko->ja");
        check(VoiceCommandRouter.liveTranslateTarget("こんにちは", "한국어↔일본어").equals("한국어"), "ja->ko");
        check(VoiceCommandRouter.liveTranslateTarget("Good morning", "한국어↔일본어").equals("한국어"), "en->ko in ja mode");
        check(VoiceCommandRouter.liveTranslateTarget("Hello", "자동→한국어").equals("한국어"), "auto->ko english");
        check(VoiceCommandRouter.liveTranslateTarget("안녕하세요", "자동→한국어").equals("한국어"), "auto->ko korean");

        // ---------------- translation-only prompt format
        String p1 = VoiceCommandRouter.liveTranslatePrompt("안녕하세요", "한국어↔영어");
        check(p1.equals("다음 문장을 자연스러운 영어로만 짧게 번역해 줘(설명 없이 번역문만): 안녕하세요"),
                "ko->en prompt: [" + p1 + "]");
        String p2 = VoiceCommandRouter.liveTranslatePrompt("  Good morning  ", "한국어↔영어");
        check(p2.equals("다음 문장을 자연스러운 한국어로만 짧게 번역해 줘(설명 없이 번역문만): Good morning"),
                "en->ko prompt trimmed: [" + p2 + "]");
        String p3 = VoiceCommandRouter.liveTranslatePrompt("오늘 날씨 어때", "한국어↔일본어");
        check(p3.contains("일본어로만 짧게 번역") && p3.endsWith("오늘 날씨 어때"), "ko->ja prompt: [" + p3 + "]");
        String p4 = VoiceCommandRouter.liveTranslatePrompt("Where is the station?", "자동→한국어");
        check(p4.contains("한국어로만 짧게 번역") && p4.endsWith("Where is the station?"), "auto->ko prompt: [" + p4 + "]");
        check(VoiceCommandRouter.liveTranslatePrompt("", "한국어↔영어").isEmpty(), "blank heard -> empty prompt");
        check(VoiceCommandRouter.liveTranslatePrompt(null, "한국어↔영어").isEmpty(), "null heard -> empty prompt");
        check(p1.contains("설명 없이 번역문만"), "prompt asks translation only");

        // ---------------- cleaning Gemini response for subtitle / TTS
        check(VoiceCommandRouter.cleanTranslationResult("번역: Hello!").equals("Hello!"), "strip 번역: prefix");
        check(VoiceCommandRouter.cleanTranslationResult("**번역 결과:** 안녕하세요").equals("안녕하세요"),
                "strip markdown prefix: [" + VoiceCommandRouter.cleanTranslationResult("**번역 결과:** 안녕하세요") + "]");
        check(VoiceCommandRouter.cleanTranslationResult("번역 결과\nHello there").equals("Hello there"),
                "strip 번역 결과 newline: [" + VoiceCommandRouter.cleanTranslationResult("번역 결과\nHello there") + "]");
        check(VoiceCommandRouter.cleanTranslationResult("\"Hello\"").equals("Hello"), "strip quotes");
        check(VoiceCommandRouter.cleanTranslationResult("Translation: Good night").equals("Good night"), "strip English prefix");
        check(VoiceCommandRouter.cleanTranslationResult("```\nHello\n```").equals("Hello"), "strip code fence");
        check(VoiceCommandRouter.cleanTranslationResult("번역기 추천 목록").startsWith("번역기"),
                "does not strip non-prefix word: [" + VoiceCommandRouter.cleanTranslationResult("번역기 추천 목록") + "]");
        check(VoiceCommandRouter.cleanTranslationResult("  ").isEmpty(), "blank -> empty");
        check(VoiceCommandRouter.cleanTranslationResult(null).isEmpty(), "null -> empty");

        // ---------------- existing command routing unaffected
        check(VoiceCommandRouter.parseKind("이거 번역해줘") == VoiceCommandRouter.Kind.TRANSLATE, "existing translate routing intact");

        System.out.println("LiveTranslateLogicTest OK");
    }
}
