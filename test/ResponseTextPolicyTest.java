import com.way2789.aiglass.core.ResponseTextPolicy;

/** Host-JVM tests for v1.3 Gemini response TTS text handling. */
public class ResponseTextPolicyTest {

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) {
        // Markdown cleanup for TTS
        String cleaned = ResponseTextPolicy.cleanForSpeech("## 번역 결과\n* **안녕하세요** 입니다.\n```\ncode\n```");
        check(cleaned.contains("번역 결과"), "heading text kept: " + cleaned);
        check(cleaned.contains("안녕하세요"), "bold text kept: " + cleaned);
        check(!cleaned.contains("*") && !cleaned.contains("#") && !cleaned.contains("`"),
                "markdown symbols removed: " + cleaned);

        check(ResponseTextPolicy.cleanForSpeech(null).isEmpty(), "null -> empty");
        check(ResponseTextPolicy.cleanForSpeech("  ").isEmpty(), "blank -> empty");

        // Duplicate detection
        check(ResponseTextPolicy.isSameResponse("안녕하세요!", "안녕하세요"), "same normalized response");
        check(!ResponseTextPolicy.isSameResponse("안녕하세요", "잘 가세요"), "different responses");
        check(!ResponseTextPolicy.isSameResponse("", ""), "empty never matches");

        // Echo guard
        check(ResponseTextPolicy.isUserEcho("이거 번역해줘", "이거 번역해줘"), "exact echo");
        check(ResponseTextPolicy.isUserEcho("이거 번역해줘!", "이거 번역해줘"), "punctuation echo");
        check(!ResponseTextPolicy.isUserEcho("이 문장은 '이거'가 아니라 오늘의 날씨를 묻는 질문입니다.", "이거 번역해줘"),
                "real answer is not echo");
        check(!ResponseTextPolicy.isUserEcho("아무 답", ""), "no prompt -> not echo");

        // Long response is capped
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 300; i++) longText.append("가나다라마 ");
        String capped = ResponseTextPolicy.cleanForSpeech(longText.toString());
        check(capped.length() <= ResponseTextPolicy.MAX_SPEECH_CHARS + 1, "capped length: " + capped.length());

        System.out.println("ResponseTextPolicyTest OK");
    }
}
