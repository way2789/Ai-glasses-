import com.way2789.aiglass.core.RoutineLogic;
import com.way2789.aiglass.core.RoutineLogic.Action;
import com.way2789.aiglass.core.RoutineLogic.RoutineItem;
import com.way2789.aiglass.core.RoutineLogic.Trigger;
import com.way2789.aiglass.core.VoiceCommandRouter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Host-JVM tests for v1.4 routines (RoutineLogic + routine voice routing). */
public class RoutineLogicTest {

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) throws Exception {
        // ---------------- default sample routines (seeded once)
        List<RoutineItem> defaults = RoutineLogic.defaultRoutines();
        check(defaults.size() == 3, "3 default routines");
        RoutineItem morning = defaults.get(0);
        check("아침 브리핑".equals(morning.title), "morning title: " + morning.title);
        check(morning.trigger() == Trigger.TIME && morning.hour == 7 && morning.minute == 30, "morning 07:30");
        check(morning.action() == Action.GEMINI_PROMPT, "morning GEMINI_PROMPT");
        check("오늘 날씨랑 중요한 일 짧게 브리핑해 줘".equals(morning.actionPayload), "morning payload");
        RoutineItem ble = defaults.get(1);
        check(ble.trigger() == Trigger.ON_BLE_CONNECT, "ble trigger");
        check(ble.action() == Action.MODE_PRESET && "VOICE_ON|PHOTO_TRANSLATE".equals(ble.actionPayload), "ble preset");
        RoutineItem memory = defaults.get(2);
        check(memory.trigger() == Trigger.TIME && memory.hour == 22 && memory.minute == 0, "memory 22:00");
        check(memory.action() == Action.MEMORY_SUMMARY, "memory summary action");
        for (RoutineItem item : defaults) {
            check(item.enabled, "default enabled: " + item.title);
            check(item.id != null && !item.id.isEmpty(), "default has id");
            check(item.lastRunDate.isEmpty(), "default lastRunDate empty");
        }
        check(!defaults.get(0).id.equals(defaults.get(1).id) && !defaults.get(1).id.equals(defaults.get(2).id),
                "default ids unique");

        // ---------------- seedForNow: already-passed TIME routines are marked today (no burst on install)
        List<RoutineItem> seed8 = RoutineLogic.seedForNow("2026-12-21", 8, 0);
        check("2026-12-21".equals(seed8.get(0).lastRunDate), "07:30 past at 08:00 -> marked today");
        check(seed8.get(2).lastRunDate.isEmpty(), "22:00 future at 08:00 -> not marked");
        check(seed8.get(1).lastRunDate.isEmpty(), "ble routine untouched by seeding");
        List<RoutineItem> seed23 = RoutineLogic.seedForNow("2026-12-21", 23, 0);
        check("2026-12-21".equals(seed23.get(2).lastRunDate), "22:00 past at 23:00 -> marked today");
        List<RoutineItem> seed6 = RoutineLogic.seedForNow("2026-12-21", 6, 0);
        check(seed6.get(0).lastRunDate.isEmpty() && seed6.get(2).lastRunDate.isEmpty(), "nothing past at 06:00");

        // ---------------- JSON round-trip (org.json)
        List<RoutineItem> items = new ArrayList<>(RoutineLogic.defaultRoutines());
        RoutineItem custom = new RoutineItem();
        custom.id = "custom-1";
        custom.title = "주문 \"번역\" 테스트\n줄바꿈";
        custom.triggerType = "MANUAL";
        custom.hour = 13;
        custom.minute = 5;
        custom.actionType = "TTS_SAY";
        custom.actionPayload = "따옴표 \"백슬래시 \\ 한글 😀";
        custom.enabled = false;
        custom.lastRunDate = "2026-12-20";
        items.add(custom);

        String json = RoutineLogic.toJsonArray(items).toString();
        List<RoutineItem> parsed = RoutineLogic.parseRoutines(json);
        check(parsed.size() == 4, "json round-trip size: " + parsed.size());
        RoutineItem p0 = parsed.get(0);
        check("default-morning-briefing".equals(p0.id) && "아침 브리핑".equals(p0.title), "parsed morning");
        check(p0.trigger() == Trigger.TIME && p0.hour == 7 && p0.minute == 30, "parsed time");
        check(p0.action() == Action.GEMINI_PROMPT && "오늘 날씨랑 중요한 일 짧게 브리핑해 줘".equals(p0.actionPayload),
                "parsed payload");
        check(p0.enabled, "parsed enabled");
        RoutineItem p3 = parsed.get(3);
        check("custom-1".equals(p3.id), "parsed custom id");
        check("주문 \"번역\" 테스트\n줄바꿈".equals(p3.title), "parsed escapes: [" + p3.title + "]");
        check(p3.trigger() == Trigger.MANUAL && p3.action() == Action.TTS_SAY, "parsed custom enums");
        check("따옴표 \"백슬래시 \\ 한글 😀".equals(p3.actionPayload), "parsed payload escapes: [" + p3.actionPayload + "]");
        check(!p3.enabled && "2026-12-20".equals(p3.lastRunDate), "parsed custom flags");
        check(p3.hour == 13 && p3.minute == 5, "parsed custom time");

        // corrupt / empty input must not throw
        check(RoutineLogic.parseRoutines("not json").isEmpty(), "corrupt json -> empty");
        check(RoutineLogic.parseRoutines("").isEmpty(), "empty json -> empty");
        check(RoutineLogic.parseRoutines((String) null).isEmpty(), "null json -> empty");

        // ---------------- isDue (TIME trigger, same-day dedupe, catch-up)
        RoutineItem t = RoutineLogic.defaultRoutines().get(0); // 07:30
        check(!RoutineLogic.isDue(t, 7, 29, "2026-12-21"), "before time -> not due");
        check(RoutineLogic.isDue(t, 7, 30, "2026-12-21"), "exact time -> due");
        check(RoutineLogic.isDue(t, 9, 0, "2026-12-21"), "missed earlier today -> catch-up due");
        t.markRun("2026-12-21");
        check(!RoutineLogic.isDue(t, 9, 0, "2026-12-21"), "already ran today -> not due again");
        check(RoutineLogic.isDue(t, 7, 30, "2026-12-22"), "next day -> due again");
        t.lastRunDate = "";
        t.enabled = false;
        check(!RoutineLogic.isDue(t, 9, 0, "2026-12-21"), "disabled -> not due");
        t.enabled = true;
        check(!RoutineLogic.isDue(RoutineLogic.defaultRoutines().get(1), 23, 59, "2026-12-21"),
                "ON_BLE_CONNECT routine never time-due");
        check(!RoutineLogic.isDue(null, 12, 0, "2026-12-21"), "null -> not due");

        // ---------------- dueTimeRoutines
        List<RoutineItem> base = RoutineLogic.defaultRoutines();
        List<RoutineItem> due730 = RoutineLogic.dueTimeRoutines(base, 7, 30, "2026-12-21");
        check(due730.size() == 1 && "아침 브리핑".equals(due730.get(0).title), "07:30 due -> morning only");
        List<RoutineItem> due2200 = RoutineLogic.dueTimeRoutines(base, 22, 0, "2026-12-21");
        check(due2200.size() == 2, "22:00 due -> morning(catch-up) + memory");
        base.get(0).markRun("2026-12-21");
        due2200 = RoutineLogic.dueTimeRoutines(base, 22, 0, "2026-12-21");
        check(due2200.size() == 1 && "오늘 기억 요약".equals(due2200.get(0).title), "marked morning filtered out");

        // ---------------- triggeredBy (event triggers)
        List<RoutineItem> base2 = RoutineLogic.defaultRoutines();
        List<RoutineItem> bleTrig = RoutineLogic.triggeredBy(base2, Trigger.ON_BLE_CONNECT);
        check(bleTrig.size() == 1 && bleTrig.get(0).title.contains("글래스 연결"), "ble trigger match");
        check(RoutineLogic.triggeredBy(base2, Trigger.ON_APP_START).isEmpty(), "no app-start default");
        base2.get(1).enabled = false;
        check(RoutineLogic.triggeredBy(base2, Trigger.ON_BLE_CONNECT).isEmpty(), "disabled ble routine skipped");
        base2.get(1).enabled = true;

        RoutineItem appStart = new RoutineItem();
        appStart.id = "app-1";
        appStart.title = "앱 시작 인사";
        appStart.triggerType = "ON_APP_START";
        appStart.actionType = "TTS_SAY";
        appStart.actionPayload = "안녕하세요";
        appStart.enabled = true;
        List<RoutineItem> withApp = new ArrayList<>(base2);
        withApp.add(appStart);
        List<RoutineItem> appTrig = RoutineLogic.triggeredBy(withApp, Trigger.ON_APP_START);
        check(appTrig.size() == 1 && "app-1".equals(appTrig.get(0).id), "app-start trigger match");

        // ---------------- markRun / findById
        RoutineLogic.markRun(withApp, "app-1", "2026-12-21");
        check("2026-12-21".equals(appStart.lastRunDate), "markRun sets lastRunDate");
        check(RoutineLogic.findById(withApp, "app-1") == appStart, "findById");
        check(RoutineLogic.findById(withApp, "missing") == null, "findById missing -> null");

        // ---------------- voice command routing
        check(VoiceCommandRouter.parseKind("루틴 아침 브리핑 실행") == VoiceCommandRouter.Kind.ROUTINE, "루틴 ... -> ROUTINE");
        check(VoiceCommandRouter.parseKind("루틴 오늘 기억 요약") == VoiceCommandRouter.Kind.ROUTINE, "루틴 name -> ROUTINE");
        check(VoiceCommandRouter.parseKind("아침 브리핑 실행") == VoiceCommandRouter.Kind.ROUTINE, "name 실행 -> ROUTINE");
        check(VoiceCommandRouter.parseKind("오늘 기억 요약 실행해줘") == VoiceCommandRouter.Kind.ROUTINE, "name 실행해줘 -> ROUTINE");
        // existing routing must not regress
        check(VoiceCommandRouter.parseKind("기억해 오후 3시 약속") == VoiceCommandRouter.Kind.REMEMBER, "REMEMBER kept");
        check(VoiceCommandRouter.parseKind("이거 번역해줘") == VoiceCommandRouter.Kind.TRANSLATE, "TRANSLATE kept");
        check(VoiceCommandRouter.parseKind("이 앞에 뭐 있어") == VoiceCommandRouter.Kind.DESCRIBE, "DESCRIBE kept");
        check(VoiceCommandRouter.parseKind("글자 읽어줘") == VoiceCommandRouter.Kind.RECOGNIZE, "RECOGNIZE kept");
        check(VoiceCommandRouter.parseKind("오늘 날씨 어때?") == VoiceCommandRouter.Kind.GENERAL_GEMINI, "free speech kept");

        check("아침 브리핑".equals(RoutineLogic.routineQuery("루틴 아침 브리핑 실행")),
                "routineQuery: [" + RoutineLogic.routineQuery("루틴 아침 브리핑 실행") + "]");
        check("오늘 기억 요약".equals(RoutineLogic.routineQuery("루틴 오늘 기억 요약 실행해줘")),
                "routineQuery 실행해줘: [" + RoutineLogic.routineQuery("루틴 오늘 기억 요약 실행해줘") + "]");
        check("아침 브리핑".equals(RoutineLogic.routineQuery("아침 브리핑 실행")),
                "routineQuery no prefix: [" + RoutineLogic.routineQuery("아침 브리핑 실행") + "]");
        check("아침 브리핑".equals(VoiceCommandRouter.routineQuery("루틴 아침 브리핑")), "router routineQuery");

        RoutineItem found = RoutineLogic.findByVoiceCommand(withApp, "루틴 아침 브리핑 실행");
        check(found != null && "아침 브리핑".equals(found.title), "voice match morning");
        found = RoutineLogic.findByVoiceCommand(withApp, "루틴 오늘 기억 요약 실행");
        check(found != null && "오늘 기억 요약".equals(found.title), "voice match memory");
        found = RoutineLogic.findByVoiceCommand(withApp, "글래스 연결 시 자동 번역+음성대기 실행");
        check(found != null && "default-ble-connect".equals(found.id), "voice match ble preset");
        found = RoutineLogic.findByVoiceCommand(withApp, "루틴 앱 시작 인사 실행");
        check(found != null && "app-1".equals(found.id), "voice match custom app routine");
        check(RoutineLogic.findByVoiceCommand(withApp, "루틴 없는 거 실행") == null, "unknown routine -> null");
        appStart.enabled = false;
        check(RoutineLogic.findByVoiceCommand(withApp, "루틴 앱 시작 인사 실행") == null, "disabled routine not matched");
        appStart.enabled = true;

        // ---------------- MODE_PRESET
        List<String> tokens = RoutineLogic.parsePresetTokens("voice_on|photo_translate");
        check(tokens.equals(Arrays.asList("VOICE_ON", "PHOTO_TRANSLATE")), "parsePresetTokens: " + tokens);
        List<String> aliasTokens = RoutineLogic.parsePresetTokens("AUTO_TRANSLATE, tts_off | bogus");
        check(aliasTokens.equals(Arrays.asList("PHOTO_TRANSLATE", "TTS_OFF")), "alias/unknown tokens: " + aliasTokens);
        String desc = RoutineLogic.presetDescription("VOICE_ON|PHOTO_TRANSLATE");
        check(desc.contains("음성 대기 ON") && desc.contains("자동 번역"), "presetDescription: " + desc);
        check("VOICE_ON|PHOTO_TRANSLATE".equals(RoutineLogic.defaultActionPayload(Action.MODE_PRESET)), "default preset payload");
        check(RoutineLogic.defaultActionPayload(Action.TTS_SAY).isEmpty(), "no default payload for TTS");

        // ---------------- memory summary
        String s1 = RoutineLogic.buildMemorySummary(Arrays.asList("수학 숙제", "우유 사기"),
                Arrays.asList("수학 숙제", "우유 사기", "옛날 기억"));
        check(s1.contains("2개") && s1.contains("수학 숙제") && s1.contains("우유 사기"), "summary today: " + s1);
        String s2 = RoutineLogic.buildMemorySummary(new ArrayList<>(), Arrays.asList("옛날 기억"));
        check(s2.contains("오늘 저장한 기억은 없") && s2.contains("옛날 기억"), "summary recent fallback: " + s2);
        String s3 = RoutineLogic.buildMemorySummary(new ArrayList<>(), new ArrayList<>());
        check(s3.contains("없습니다"), "summary empty: " + s3);

        // ---------------- labels / formatting
        check("07:05".equals(RoutineLogic.formatTime(7, 5)), "formatTime");
        check("매일 지정 시각".equals(Trigger.TIME.label()), "trigger label TIME");
        check("글래스 연결 시".equals(Trigger.ON_BLE_CONNECT.label()), "trigger label BLE");
        check("앱 시작 시".equals(Trigger.ON_APP_START.label()), "trigger label APP_START");
        check("수동 실행".equals(Trigger.MANUAL.label()), "trigger label MANUAL");
        check("Gemini 질문/실행".equals(Action.GEMINI_PROMPT.label()), "action label GEMINI");
        check("오늘 기억 읽어주기".equals(Action.MEMORY_SUMMARY.label()), "action label MEMORY");
        check("음성대기·사진모드 켜기".equals(Action.MODE_PRESET.label()), "action label PRESET");
        check("TTS 안내".equals(Action.TTS_SAY.label()), "action label TTS");
        RoutineItem d = RoutineLogic.defaultRoutines().get(0);
        check(d.describe().contains("아침 브리핑") && d.describe().contains("07:30"), "describe: " + d.describe());
        check(d.toString().equals(d.describe()), "toString == describe");
        d.enabled = false;
        check(d.describe().startsWith("○"), "disabled marker: " + d.describe());

        System.out.println("RoutineLogicTest OK");
    }
}
