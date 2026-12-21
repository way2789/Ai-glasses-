package com.way2789.aiglass.core;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * v1.5 pure-Java quick prompt chips logic (org.json only, host-JVM testable).
 *
 * A quick prompt chip is a one-tap question sent to the resident Gemini:
 *  - label       : short chip caption shown in the resident dock
 *  - prompt      : full prompt text sent to Gemini (falls back to label when blank)
 *  - attachPhoto : when true, the latest captured/received photo is attached automatically
 *                  if one exists
 *
 * Default chips are seeded once by QuickPromptStore when quick_prompts.json does not exist.
 */
public final class QuickPromptLogic {

    public static final int MAX_PROMPTS = 24;
    public static final int MAX_LABEL_CHARS = 20;

    public static class QuickPrompt {
        public String id = "";
        public String label = "";
        public String prompt = "";
        public boolean attachPhoto = false;

        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", id == null ? "" : id);
                obj.put("label", label == null ? "" : label);
                obj.put("prompt", prompt == null ? "" : prompt);
                obj.put("attachPhoto", attachPhoto);
            } catch (Exception ignored) {
            }
            return obj;
        }

        public static QuickPrompt fromJson(JSONObject obj) {
            QuickPrompt item = new QuickPrompt();
            if (obj == null) return item;
            item.id = obj.optString("id", "");
            item.label = obj.optString("label", "");
            item.prompt = obj.optString("prompt", "");
            item.attachPhoto = obj.optBoolean("attachPhoto", false);
            return item;
        }

        @Override
        public String toString() {
            return label == null ? "" : label;
        }
    }

    private QuickPromptLogic() {
    }

    /** Default chips: 영어로 말해줘 · 핵심만 3줄 요약 · 이거 얼마야? · 일본어로 번역 */
    public static List<QuickPrompt> defaultPrompts() {
        List<QuickPrompt> list = new ArrayList<>();
        list.add(named("default-english", "영어로 말해줘", "영어로 말해줘", false));
        list.add(named("default-summary", "핵심만 3줄 요약", "핵심만 3줄로 요약해 줘.", true));
        list.add(named("default-price", "이거 얼마야?", "이거 얼마야? 제품명과 가격을 알려 줘.", true));
        list.add(named("default-japanese", "일본어로 번역", "일본어로 번역해 줘", true));
        return list;
    }

    private static QuickPrompt named(String id, String label, String prompt, boolean attachPhoto) {
        QuickPrompt item = new QuickPrompt();
        item.id = id;
        item.label = label;
        item.prompt = prompt;
        item.attachPhoto = attachPhoto;
        return item;
    }

    public static JSONArray toJsonArray(List<QuickPrompt> items) {
        JSONArray arr = new JSONArray();
        if (items == null) return arr;
        for (QuickPrompt item : items) {
            if (item != null) arr.put(item.toJson());
        }
        return arr;
    }

    public static List<QuickPrompt> parsePrompts(String jsonText) {
        List<QuickPrompt> list = new ArrayList<>();
        if (jsonText == null || jsonText.trim().isEmpty()) return list;
        try {
            return parsePrompts(new JSONArray(jsonText));
        } catch (Exception e) {
            return list;
        }
    }

    public static List<QuickPrompt> parsePrompts(JSONArray array) {
        List<QuickPrompt> list = new ArrayList<>();
        if (array == null) return list;
        for (int i = 0; i < array.length(); i++) {
            try {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) continue;
                QuickPrompt item = QuickPrompt.fromJson(obj);
                String label = item.label == null ? "" : item.label.trim();
                if (label.isEmpty()) continue;
                item.label = label;
                if (item.prompt == null || item.prompt.trim().isEmpty()) item.prompt = label;
                if (item.id == null || item.id.trim().isEmpty()) item.id = UUID.randomUUID().toString();
                list.add(item);
            } catch (Exception ignored) {
            }
        }
        return list;
    }

    /**
     * Build a new user chip from the "+ 추가" dialog. Returns null when the label is blank.
     * The prompt falls back to the label when left empty (e.g. "영어로 말해줘").
     */
    public static QuickPrompt createUserPrompt(String label, String prompt, boolean attachPhoto) {
        String l = label == null ? "" : label.trim().replaceAll("\\s+", " ");
        if (l.isEmpty()) return null;
        if (l.length() > MAX_LABEL_CHARS) l = l.substring(0, MAX_LABEL_CHARS).trim();
        String p = prompt == null ? "" : prompt.trim();
        if (p.isEmpty()) p = l;
        QuickPrompt item = new QuickPrompt();
        item.id = UUID.randomUUID().toString();
        item.label = l;
        item.prompt = p;
        item.attachPhoto = attachPhoto;
        return item;
    }

    /** Effective prompt for a chip (trimmed; falls back to label). */
    public static String promptFor(QuickPrompt item) {
        if (item == null) return "";
        String p = item.prompt == null ? "" : item.prompt.trim();
        if (p.isEmpty()) p = item.label == null ? "" : item.label.trim();
        return p;
    }

    /** True when this chip should attach the latest photo (only if the chip opted in and a photo exists). */
    public static boolean shouldAttachPhoto(QuickPrompt item, boolean hasLatestPhoto) {
        return item != null && hasLatestPhoto && item.attachPhoto;
    }

    public static QuickPrompt findById(List<QuickPrompt> items, String id) {
        if (items == null || id == null) return null;
        for (QuickPrompt item : items) {
            if (item != null && id.equals(item.id)) return item;
        }
        return null;
    }

    public static boolean deleteById(List<QuickPrompt> items, String id) {
        if (items == null || id == null) return false;
        for (int i = 0; i < items.size(); i++) {
            QuickPrompt item = items.get(i);
            if (item != null && id.equals(item.id)) {
                items.remove(i);
                return true;
            }
        }
        return false;
    }

    /** Case-insensitive label lookup used to prevent obvious duplicate chips. */
    public static boolean hasLabel(List<QuickPrompt> items, String label) {
        if (items == null || label == null) return false;
        String target = label.trim().toLowerCase(Locale.ROOT);
        if (target.isEmpty()) return false;
        for (QuickPrompt item : items) {
            if (item != null && item.label != null
                    && item.label.trim().toLowerCase(Locale.ROOT).equals(target)) {
                return true;
            }
        }
        return false;
    }
}
