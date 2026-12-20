package com.way2789.aiglass.core;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * v1.4 pure-Java routine logic (org.json only — bundled with Android, no external libraries;
 * host-JVM testable via test/run_tests.sh).
 *
 * A routine is: trigger (WHEN) + action (WHAT).
 *  - triggerType : TIME (daily at hour:minute) | ON_BLE_CONNECT | ON_APP_START | MANUAL
 *  - actionType  : GEMINI_PROMPT | MEMORY_SUMMARY | MODE_PRESET | TTS_SAY
 *  - lastRunDate : YYYY-MM-DD of the last execution (prevents duplicate TIME runs in a day)
 */
public final class RoutineLogic {

    public static final String DEFAULT_MODE_PRESET = "VOICE_ON|PHOTO_TRANSLATE";

    public enum Trigger {
        TIME,
        ON_BLE_CONNECT,
        ON_APP_START,
        MANUAL;

        public static Trigger fromName(String name) {
            if (name == null) return MANUAL;
            String n = name.trim().toUpperCase(Locale.ROOT);
            for (Trigger t : values()) {
                if (t.name().equals(n)) return t;
            }
            return MANUAL;
        }

        public String label() {
            switch (this) {
                case TIME: return "매일 지정 시각";
                case ON_BLE_CONNECT: return "글래스 연결 시";
                case ON_APP_START: return "앱 시작 시";
                case MANUAL:
                default: return "수동 실행";
            }
        }
    }

    public enum Action {
        GEMINI_PROMPT,
        MEMORY_SUMMARY,
        MODE_PRESET,
        TTS_SAY;

        public static Action fromName(String name) {
            if (name == null) return GEMINI_PROMPT;
            String n = name.trim().toUpperCase(Locale.ROOT);
            for (Action a : values()) {
                if (a.name().equals(n)) return a;
            }
            return GEMINI_PROMPT;
        }

        public String label() {
            switch (this) {
                case GEMINI_PROMPT: return "Gemini 질문/실행";
                case MEMORY_SUMMARY: return "오늘 기억 읽어주기";
                case MODE_PRESET: return "음성대기·사진모드 켜기";
                case TTS_SAY:
                default: return "TTS 안내";
            }
        }
    }

    public static class RoutineItem {
        public String id = "";
        public String title = "";
        public String triggerType = Trigger.MANUAL.name();
        public int hour = 7;
        public int minute = 30;
        public String actionType = Action.GEMINI_PROMPT.name();
        public String actionPayload = "";
        public boolean enabled = true;
        public String lastRunDate = "";

        public Trigger trigger() {
            return Trigger.fromName(triggerType);
        }

        public Action action() {
            return Action.fromName(actionType);
        }

        public void markRun(String todayKey) {
            lastRunDate = todayKey == null ? "" : todayKey;
        }

        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", id == null ? "" : id);
                obj.put("title", title == null ? "" : title);
                obj.put("triggerType", trigger().name());
                obj.put("hour", hour);
                obj.put("minute", minute);
                obj.put("actionType", action().name());
                obj.put("actionPayload", actionPayload == null ? "" : actionPayload);
                obj.put("enabled", enabled);
                obj.put("lastRunDate", lastRunDate == null ? "" : lastRunDate);
            } catch (Exception ignored) {
            }
            return obj;
        }

        public static RoutineItem fromJson(JSONObject obj) {
            RoutineItem item = new RoutineItem();
            if (obj == null) return item;
            item.id = obj.optString("id", "");
            item.title = obj.optString("title", "");
            item.triggerType = Trigger.fromName(obj.optString("triggerType", Trigger.MANUAL.name())).name();
            item.hour = clamp(obj.optInt("hour", 7), 0, 23);
            item.minute = clamp(obj.optInt("minute", 0), 0, 59);
            item.actionType = Action.fromName(obj.optString("actionType", Action.GEMINI_PROMPT.name())).name();
            item.actionPayload = obj.optString("actionPayload", "");
            item.enabled = obj.optBoolean("enabled", true);
            item.lastRunDate = obj.optString("lastRunDate", "");
            return item;
        }

        /** 목록 행에 표시할 요약 한줄 */
        public String describe() {
            String when = trigger() == Trigger.TIME
                    ? "매일 " + formatTime(hour, minute) : trigger().label();
            String payload = (actionPayload == null || actionPayload.trim().isEmpty())
                    ? "" : " · " + shorten(actionPayload.trim(), 26);
            return (enabled ? "● " : "○ ") + "[" + when + "] " + title
                    + " — " + action().label() + payload;
        }

        @Override
        public String toString() {
            return describe();
        }
    }

    private RoutineLogic() {
    }

    // ------------------------------------------------------------------ 기본 샘플 루틴(최초 1회 시드)

    public static List<RoutineItem> defaultRoutines() {
        List<RoutineItem> list = new ArrayList<>();

        RoutineItem morning = new RoutineItem();
        morning.id = "default-morning-briefing";
        morning.title = "아침 브리핑";
        morning.triggerType = Trigger.TIME.name();
        morning.hour = 7;
        morning.minute = 30;
        morning.actionType = Action.GEMINI_PROMPT.name();
        morning.actionPayload = "오늘 날씨랑 중요한 일 짧게 브리핑해 줘";
        morning.enabled = true;
        list.add(morning);

        RoutineItem ble = new RoutineItem();
        ble.id = "default-ble-connect";
        ble.title = "글래스 연결 시 자동 번역+음성대기";
        ble.triggerType = Trigger.ON_BLE_CONNECT.name();
        ble.hour = 0;
        ble.minute = 0;
        ble.actionType = Action.MODE_PRESET.name();
        ble.actionPayload = DEFAULT_MODE_PRESET;
        ble.enabled = true;
        list.add(ble);

        RoutineItem memory = new RoutineItem();
        memory.id = "default-memory-summary";
        memory.title = "오늘 기억 요약";
        memory.triggerType = Trigger.TIME.name();
        memory.hour = 22;
        memory.minute = 0;
        memory.actionType = Action.MEMORY_SUMMARY.name();
        memory.actionPayload = "";
        memory.enabled = true;
        list.add(memory);

        return list;
    }

    /**
     * 최초 시드용: 오늘 이미 지나간 시각의 TIME 샘플 루틴은 오늘 실행한 것으로 표시해
     * 설치 직후 한꺼번에 실행되는 일을 막는다(내일부터 정상 실행).
     */
    public static List<RoutineItem> seedForNow(String todayKey, int nowHour, int nowMinute) {
        List<RoutineItem> list = defaultRoutines();
        String today = todayKey == null ? "" : todayKey;
        int now = minutesOfDay(nowHour, nowMinute);
        for (RoutineItem item : list) {
            if (item.trigger() == Trigger.TIME && minutesOfDay(item.hour, item.minute) <= now) {
                item.lastRunDate = today;
            }
        }
        return list;
    }

    // ------------------------------------------------------------------ JSON 직렬화

    public static JSONArray toJsonArray(List<RoutineItem> items) {
        JSONArray arr = new JSONArray();
        if (items == null) return arr;
        for (RoutineItem item : items) {
            if (item != null) arr.put(item.toJson());
        }
        return arr;
    }

    public static List<RoutineItem> parseRoutines(String jsonText) {
        List<RoutineItem> list = new ArrayList<>();
        if (jsonText == null || jsonText.trim().isEmpty()) return list;
        try {
            return parseRoutines(new JSONArray(jsonText));
        } catch (Exception e) {
            return list;
        }
    }

    public static List<RoutineItem> parseRoutines(JSONArray array) {
        List<RoutineItem> list = new ArrayList<>();
        if (array == null) return list;
        for (int i = 0; i < array.length(); i++) {
            try {
                JSONObject obj = array.optJSONObject(i);
                if (obj != null) list.add(RoutineItem.fromJson(obj));
            } catch (Exception ignored) {
            }
        }
        return list;
    }

    // ------------------------------------------------------------------ 시각 · 날짜

    public static String formatTime(int hour, int minute) {
        return String.format(Locale.US, "%02d:%02d", hour, minute);
    }

    public static int minutesOfDay(int hour, int minute) {
        return hour * 60 + minute;
    }

    /** epoch millis -> "YYYY-MM-DD" (로컬 시간대) */
    public static String todayKey(long nowMillis) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(nowMillis));
    }

    // ------------------------------------------------------------------ TIME 트리거 판정

    /**
     * 오늘 예정 시각이 되었거나 지났는데(앱이 꺼져 있어 놓친 경우 포함) 아직 오늘 실행하지 않은
     * 활성 TIME 루틴이면 true. 같은 날 이미 실행했으면(lastRunDate == todayKey) false.
     */
    public static boolean isDue(RoutineItem item, int nowHour, int nowMinute, String todayKey) {
        if (item == null || !item.enabled) return false;
        if (item.trigger() != Trigger.TIME) return false;
        if (todayKey != null && !todayKey.isEmpty() && todayKey.equals(item.lastRunDate)) return false;
        return minutesOfDay(nowHour, nowMinute) >= minutesOfDay(item.hour, item.minute);
    }

    public static List<RoutineItem> dueTimeRoutines(List<RoutineItem> items, int nowHour, int nowMinute, String todayKey) {
        List<RoutineItem> due = new ArrayList<>();
        if (items == null) return due;
        for (RoutineItem item : items) {
            if (isDue(item, nowHour, nowMinute, todayKey)) due.add(item);
        }
        return due;
    }

    // ------------------------------------------------------------------ 이벤트 트리거

    public static List<RoutineItem> triggeredBy(List<RoutineItem> items, Trigger trigger) {
        List<RoutineItem> out = new ArrayList<>();
        if (items == null || trigger == null) return out;
        for (RoutineItem item : items) {
            if (item != null && item.enabled && item.trigger() == trigger) out.add(item);
        }
        return out;
    }

    public static RoutineItem findById(List<RoutineItem> items, String id) {
        if (items == null || id == null) return null;
        for (RoutineItem item : items) {
            if (item != null && id.equals(item.id)) return item;
        }
        return null;
    }

    public static void markRun(List<RoutineItem> items, String id, String todayKey) {
        RoutineItem item = findById(items, id);
        if (item != null) item.markRun(todayKey);
    }

    // ------------------------------------------------------------------ 음성 명령 ("루틴 ..." / "... 실행")

    private static final String[] ROUTINE_VERBS = {
            "실행해줘", "실행해 줘", "실행시켜줘", "실행시켜 줘", "실행시켜",
            "실행", "틀어줘", "틀어 줘", "틀어", "시작해줘", "시작해 줘", "시작",
            "해줘", "해 줘"
    };

    /** "루틴 아침 브리핑 실행" -> "아침 브리핑" (앞의 '루틴'과 뒤의 실행 동사를 제거) */
    public static String routineQuery(String rawText) {
        if (rawText == null) return "";
        String s = rawText.trim();
        if (s.startsWith("루틴")) {
            s = s.substring("루틴".length()).trim();
        } else if (s.toLowerCase(Locale.ROOT).startsWith("routine")) {
            s = s.substring("routine".length()).trim();
        }
        boolean changed = true;
        while (changed && !s.isEmpty()) {
            changed = false;
            for (String verb : ROUTINE_VERBS) {
                if (s.endsWith(verb)) {
                    s = s.substring(0, s.length() - verb.length()).trim();
                    changed = true;
                }
            }
        }
        s = s.replaceAll("^[\\s:,.-]+|[\\s:,.-]+$", "").trim();
        return s;
    }

    /** "루틴 ..." 으로 시작하거나 "... 실행" 형태로 끝나는 발화인지 */
    public static boolean isRoutineUtterance(String rawText) {
        if (rawText == null) return false;
        String t = rawText.trim();
        if (t.isEmpty()) return false;
        if (t.startsWith("루틴")) return true;
        if (t.toLowerCase(Locale.ROOT).startsWith("routine")) return true;
        return t.endsWith("실행") || t.endsWith("실행해줘") || t.endsWith("실행해 줘")
                || t.endsWith("실행시켜줘") || t.endsWith("실행시켜 줘");
    }

    /** 발화에서 실행할 활성 루틴을 제목 매칭으로 찾는다. 없으면 null. */
    public static RoutineItem findByVoiceCommand(List<RoutineItem> items, String utterance) {
        if (items == null || utterance == null) return null;
        String raw = utterance.trim();
        if (raw.isEmpty()) return null;
        String query = routineQuery(raw);
        String qNorm = normalize(query);
        String rawNorm = normalize(raw);

        RoutineItem best = null;
        int bestScore = 0;
        for (RoutineItem item : items) {
            if (item == null || !item.enabled) continue;
            String tNorm = normalize(item.title);
            if (tNorm.isEmpty()) continue;
            int score = 0;
            if (!qNorm.isEmpty()) {
                if (tNorm.equals(qNorm)) {
                    score = 1000 + tNorm.length();
                } else if (tNorm.contains(qNorm) || qNorm.contains(tNorm)) {
                    score = Math.min(tNorm.length(), qNorm.length());
                }
            }
            if (score == 0 && rawNorm.contains(tNorm) && rawNorm.length() > tNorm.length()) {
                // "루틴" 단어 없이 제목 + 동사만 말한 경우 (예: "아침 브리핑 실행")
                score = tNorm.length();
            }
            if (score > bestScore) {
                bestScore = score;
                best = item;
            }
        }
        return best;
    }

    private static String normalize(String text) {
        if (text == null) return "";
        return text.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Punct}]+", "");
    }

    // ------------------------------------------------------------------ MODE_PRESET

    /**
     * "VOICE_ON|PHOTO_TRANSLATE" -> [VOICE_ON, PHOTO_TRANSLATE] (대소문자 무시, 별칭 정규화).
     * 지원 토큰: VOICE_ON / VOICE_OFF / PHOTO_TRANSLATE(AUTO_TRANSLATE) /
     *            PHOTO_DESCRIBE(AUTO_DESCRIBE) / PHOTO_OFF / TTS_ON / TTS_OFF
     */
    public static List<String> parsePresetTokens(String payload) {
        List<String> tokens = new ArrayList<>();
        if (payload == null) return tokens;
        String[] parts = payload.split("[|,;/\\s]+");
        for (String part : parts) {
            String t = part.trim().toUpperCase(Locale.ROOT);
            if (t.isEmpty()) continue;
            if (t.equals("AUTO_TRANSLATE")) t = "PHOTO_TRANSLATE";
            else if (t.equals("AUTO_DESCRIBE")) t = "PHOTO_DESCRIBE";
            if (isKnownPreset(t) && !tokens.contains(t)) tokens.add(t);
        }
        return tokens;
    }

    private static boolean isKnownPreset(String token) {
        return token.equals("VOICE_ON") || token.equals("VOICE_OFF")
                || token.equals("PHOTO_TRANSLATE") || token.equals("PHOTO_DESCRIBE") || token.equals("PHOTO_OFF")
                || token.equals("TTS_ON") || token.equals("TTS_OFF");
    }

    public static String presetTokenLabel(String token) {
        if (token == null) return "";
        switch (token) {
            case "VOICE_ON": return "음성 대기 ON";
            case "VOICE_OFF": return "음성 대기 OFF";
            case "PHOTO_TRANSLATE": return "사진 자동: 자동 번역";
            case "PHOTO_DESCRIBE": return "사진 자동: 자동 설명";
            case "PHOTO_OFF": return "사진 자동: 끄기";
            case "TTS_ON": return "응답 읽기 ON";
            case "TTS_OFF": return "응답 읽기 OFF";
            default: return token;
        }
    }

    public static String presetDescription(String payload) {
        List<String> tokens = parsePresetTokens(payload);
        if (tokens.isEmpty()) return "적용할 모드가 없습니다";
        StringBuilder sb = new StringBuilder();
        for (String token : tokens) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(presetTokenLabel(token));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ 동작별 기본값 · 기억 요약

    public static String defaultActionPayload(Action action) {
        if (action == Action.MODE_PRESET) return DEFAULT_MODE_PRESET;
        return "";
    }

    /** 오늘 기억 요약 TTS 문구. todayTexts가 비면 recentTexts(최근 기억)으로 대체한다. */
    public static String buildMemorySummary(List<String> todayTexts, List<String> recentTexts) {
        if (todayTexts != null && !todayTexts.isEmpty()) {
            return "오늘 저장한 기억 " + todayTexts.size() + "개입니다. " + joinTexts(todayTexts, 5);
        }
        if (recentTexts != null && !recentTexts.isEmpty()) {
            return "오늘 저장한 기억은 없습니다. 최근 기억입니다. " + joinTexts(recentTexts, 3);
        }
        return "저장된 기억이 없습니다.";
    }

    private static String joinTexts(List<String> texts, int maxCount) {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (String text : texts) {
            if (text == null || text.trim().isEmpty()) continue;
            if (count >= maxCount) break;
            if (count > 0) sb.append(" / ");
            sb.append(shorten(text.trim().replace('\n', ' '), 70));
            count++;
        }
        return sb.toString();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String shorten(String text, int max) {
        if (text == null) return "";
        String oneLine = text.replace('\n', ' ');
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "…";
    }
}
