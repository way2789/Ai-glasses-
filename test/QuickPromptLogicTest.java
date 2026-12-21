import com.way2789.aiglass.core.QuickPromptLogic;
import com.way2789.aiglass.core.QuickPromptLogic.QuickPrompt;

import java.util.ArrayList;
import java.util.List;

/** Host-JVM tests for v1.5 quick prompt chips (QuickPromptLogic). */
public class QuickPromptLogicTest {

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) throws Exception {
        // ---------------- default chips: 영어로 말해줘 / 핵심만 3줄 요약 / 이거 얼마야? / 일본어로 번역
        List<QuickPrompt> defaults = QuickPromptLogic.defaultPrompts();
        check(defaults.size() == 4, "4 default chips: " + defaults.size());
        check("영어로 말해줘".equals(defaults.get(0).label), "chip 0 label: " + defaults.get(0).label);
        check("핵심만 3줄 요약".equals(defaults.get(1).label), "chip 1 label: " + defaults.get(1).label);
        check("이거 얼마야?".equals(defaults.get(2).label), "chip 2 label: " + defaults.get(2).label);
        check("일본어로 번역".equals(defaults.get(3).label), "chip 3 label: " + defaults.get(3).label);
        check(!defaults.get(0).attachPhoto, "english chip is text-only");
        check(defaults.get(1).attachPhoto && defaults.get(2).attachPhoto && defaults.get(3).attachPhoto,
                "photo chips opt in to photo attach");
        for (int i = 0; i < defaults.size(); i++) {
            QuickPrompt p = defaults.get(i);
            check(p.id != null && !p.id.isEmpty(), "default id present");
            check(QuickPromptLogic.promptFor(p).length() > 0, "default prompt non-empty");
            for (int j = i + 1; j < defaults.size(); j++) {
                check(!defaults.get(i).id.equals(defaults.get(j).id), "default ids unique");
            }
        }

        // ---------------- createUserPrompt validation / normalization
        check(QuickPromptLogic.createUserPrompt("  ", "프롬프트", true) == null, "blank label -> null");
        check(QuickPromptLogic.createUserPrompt(null, null, false) == null, "null label -> null");
        QuickPrompt custom = QuickPromptLogic.createUserPrompt("  날씨   알려줘  ", "  오늘 날씨 알려줘  ", true);
        check(custom != null, "custom created");
        check("날씨 알려줘".equals(custom.label), "label whitespace collapsed: [" + custom.label + "]");
        check("오늘 날씨 알려줘".equals(custom.prompt), "prompt trimmed: [" + custom.prompt + "]");
        check(custom.attachPhoto, "attach flag kept");
        check(custom.id != null && !custom.id.isEmpty(), "custom has id");

        QuickPrompt labelOnly = QuickPromptLogic.createUserPrompt("영어로 말해줘", "", false);
        check("영어로 말해줘".equals(QuickPromptLogic.promptFor(labelOnly)), "prompt falls back to label");
        check(!labelOnly.attachPhoto, "attach false kept");

        QuickPrompt longLabel = QuickPromptLogic.createUserPrompt("가나다라마바사아자차카타파하가나다라마바사아자차",
                "p", false);
        check(longLabel.label.length() <= QuickPromptLogic.MAX_LABEL_CHARS, "label capped: " + longLabel.label.length());

        check(QuickPromptLogic.createUserPrompt("A", "B", false).id
                .equals(QuickPromptLogic.createUserPrompt("A", "B", false).id) == false, "uuids unique");

        // ---------------- photo attach rule
        check(QuickPromptLogic.shouldAttachPhoto(defaults.get(2), true), "attach when opted in + photo exists");
        check(!QuickPromptLogic.shouldAttachPhoto(defaults.get(2), false), "no photo -> no attach");
        check(!QuickPromptLogic.shouldAttachPhoto(defaults.get(0), true), "text-only chip never attaches");
        check(!QuickPromptLogic.shouldAttachPhoto(null, true), "null item -> false");

        // ---------------- JSON round-trip (quotes, newline, emoji, flags)
        List<QuickPrompt> list = new ArrayList<>(QuickPromptLogic.defaultPrompts());
        QuickPrompt tricky = new QuickPrompt();
        tricky.id = "custom-1";
        tricky.label = "주문 \"테스트\"";
        tricky.prompt = "줄바꿈\n따옴표 \"백슬래시 \\ 한글 😀";
        tricky.attachPhoto = true;
        list.add(tricky);

        String json = QuickPromptLogic.toJsonArray(list).toString();
        List<QuickPrompt> parsed = QuickPromptLogic.parsePrompts(json);
        check(parsed.size() == 5, "round-trip size: " + parsed.size());
        check("영어로 말해줘".equals(parsed.get(0).label), "parsed default label");
        check(!parsed.get(0).attachPhoto, "parsed default flag");
        check(parsed.get(2).attachPhoto, "parsed default photo flag");
        QuickPrompt p4 = parsed.get(4);
        check("custom-1".equals(p4.id), "parsed custom id");
        check("주문 \"테스트\"".equals(p4.label), "parsed label escapes: [" + p4.label + "]");
        check("줄바꿈\n따옴표 \"백슬래시 \\ 한글 😀".equals(p4.prompt), "parsed prompt escapes: [" + p4.prompt + "]");
        check(p4.attachPhoto, "parsed custom attach");

        // malformed / blank / missing fields
        check(QuickPromptLogic.parsePrompts("not json").isEmpty(), "invalid json -> empty");
        check(QuickPromptLogic.parsePrompts("").isEmpty(), "empty json -> empty");
        check(QuickPromptLogic.parsePrompts((String) null).isEmpty(), "null json -> empty");
        List<QuickPrompt> fromSparse = QuickPromptLogic.parsePrompts("[{\"label\":\"제목만\"},{\"label\":\"\",\"prompt\":\"x\"}]");
        check(fromSparse.size() == 1, "sparse array keeps only labeled items: " + fromSparse.size());
        check("제목만".equals(fromSparse.get(0).prompt), "blank prompt filled with label");
        check(fromSparse.get(0).id != null && !fromSparse.get(0).id.isEmpty(), "missing id generated");

        // ---------------- find / delete / duplicate label helpers
        List<QuickPrompt> work = new ArrayList<>(QuickPromptLogic.defaultPrompts());
        check(QuickPromptLogic.findById(work, "default-price") != null, "findById existing");
        check(QuickPromptLogic.findById(work, "nope") == null, "findById missing");
        check(QuickPromptLogic.hasLabel(work, " 영어로 말해줘 "), "hasLabel trims/case-insensitive");
        check(!QuickPromptLogic.hasLabel(work, "없는 칩"), "hasLabel missing");
        check(QuickPromptLogic.deleteById(work, "default-price"), "deleteById removes");
        check(work.size() == 3 && QuickPromptLogic.findById(work, "default-price") == null, "deleted chip gone");
        check(!QuickPromptLogic.deleteById(work, "default-price"), "second delete false");

        System.out.println("QuickPromptLogicTest OK");
    }
}
