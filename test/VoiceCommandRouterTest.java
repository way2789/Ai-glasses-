import com.way2789.aiglass.core.VoiceCommandRouter;
import com.way2789.aiglass.core.VoiceCommandRouter.Kind;

/** Host-JVM tests for v1.3 voice routing to the resident Gemini. */
public class VoiceCommandRouterTest {

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) {
        // REMEMBER
        check(VoiceCommandRouter.parseKind("기억해 오후 3시 약속") == Kind.REMEMBER, "기억해 -> REMEMBER");
        check(VoiceCommandRouter.parseKind("메모 우유 사기") == Kind.REMEMBER, "메모 -> REMEMBER");
        check(VoiceCommandRouter.parseKind("기억 저장 화요일 시험") == Kind.REMEMBER, "기억 저장 -> REMEMBER");

        // TRANSLATE
        check(VoiceCommandRouter.parseKind("이거 번역해줘") == Kind.TRANSLATE, "번역 -> TRANSLATE");
        check(VoiceCommandRouter.parseKind("영어로 바꿔줘") == Kind.TRANSLATE, "영어로 -> TRANSLATE");
        check(VoiceCommandRouter.parseKind("일본어로 말해줘") == Kind.TRANSLATE, "일본어로 -> TRANSLATE");
        check(VoiceCommandRouter.parseKind("무슨 뜻이야") == Kind.TRANSLATE, "무슨 뜻 -> TRANSLATE");

        // RECOGNIZE
        check(VoiceCommandRouter.parseKind("글자 읽어줘") == Kind.RECOGNIZE, "글자 -> RECOGNIZE");
        check(VoiceCommandRouter.parseKind("여기 사물 뭐 있는지 봐줘") == Kind.RECOGNIZE, "사물 -> RECOGNIZE");
        check(VoiceCommandRouter.parseKind("읽어줘") == Kind.RECOGNIZE, "읽어줘 -> RECOGNIZE");

        // DESCRIBE
        check(VoiceCommandRouter.parseKind("이 앞에 뭐 있어") == Kind.DESCRIBE, "앞에 -> DESCRIBE");
        check(VoiceCommandRouter.parseKind("설명해줘") == Kind.DESCRIBE, "설명해 -> DESCRIBE");
        check(VoiceCommandRouter.parseKind("보여줘") == Kind.DESCRIBE, "보여 -> DESCRIBE");

        // Free-form speech is never dropped -> GENERAL_GEMINI
        check(VoiceCommandRouter.parseKind("오늘 날씨 어때?") == Kind.GENERAL_GEMINI, "free speech -> GENERAL_GEMINI");
        check(VoiceCommandRouter.parseKind("지금 몇 시야") == Kind.GENERAL_GEMINI, "free speech 2 -> GENERAL_GEMINI");
        check(VoiceCommandRouter.parseKind("") == Kind.GENERAL_GEMINI, "empty -> GENERAL_GEMINI");
        check(VoiceCommandRouter.parseKind(null) == Kind.GENERAL_GEMINI, "null -> GENERAL_GEMINI");

        // REMEMBER payload strips keywords
        check(VoiceCommandRouter.rememberPayload("기억해줘 오후 3시 약속").equals("오후 3시 약속"),
                "remember payload: [" + VoiceCommandRouter.rememberPayload("기억해줘 오후 3시 약속") + "]");
        check(VoiceCommandRouter.rememberPayload("메모 우유 사기").equals("우유 사기"),
                "memo payload: [" + VoiceCommandRouter.rememberPayload("메모 우유 사기") + "]");

        // TRANSLATE target language + content
        check(VoiceCommandRouter.translateTargetLanguage("이거 영어로 번역해줘").equals("영어"), "target english");
        check(VoiceCommandRouter.translateTargetLanguage("일본어로 바꿔줘").equals("일본어"), "target japanese");
        check(VoiceCommandRouter.translateTargetLanguage("무슨 뜻이야").equals("한국어"), "target default korean");
        check(VoiceCommandRouter.translateContent("이거 영어로 번역해줘").equals("이거"),
                "translate content: [" + VoiceCommandRouter.translateContent("이거 영어로 번역해줘") + "]");

        // translatePrompt with/without photo
        String withPhoto = VoiceCommandRouter.translatePrompt("이거 일본어로 번역해줘", true);
        check(withPhoto.contains("사진") && withPhoto.contains("일본어"), "photo translate prompt: " + withPhoto);
        String noPhoto = VoiceCommandRouter.translatePrompt("이거 영어로 번역해줘", false);
        check(noPhoto.contains("영어") && noPhoto.contains("이거"), "text translate prompt: " + noPhoto);

        // generalPrompt keeps the whole utterance verbatim
        String free = "오늘 날씨 어때? 우산 필요한지 알려줘";
        check(VoiceCommandRouter.generalPrompt(free).equals(free), "general prompt must be verbatim");
        check(VoiceCommandRouter.generalPrompt("  안녕  ").equals("안녕"), "general prompt trims");

        System.out.println("VoiceCommandRouterTest OK");
    }
}
