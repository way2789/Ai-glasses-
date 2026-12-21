import com.way2789.aiglass.core.MemoryLogic;
import com.way2789.aiglass.core.MemoryLogic.Entry;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Host-JVM tests for v1.5 memory search & markdown export (MemoryLogic). */
public class MemoryLogicTest {

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static long at(int year, int month, int day, int hour, int minute) {
        Calendar c = Calendar.getInstance();
        c.set(year, month - 1, day, hour, minute, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static void main(String[] args) {
        long dec21_1430 = at(2026, 12, 21, 14, 30);
        long dec21_0905 = at(2026, 12, 21, 9, 5);
        long dec20_2130 = at(2026, 12, 20, 21, 30);

        // ---------------- dateKey / timeKey
        check(MemoryLogic.dateKey(dec21_1430).matches("\\d{4}-\\d{2}-\\d{2}"), "dateKey format: " + MemoryLogic.dateKey(dec21_1430));
        check(MemoryLogic.timeKey(dec21_1430).equals("14:30"), "timeKey: " + MemoryLogic.timeKey(dec21_1430));

        // ---------------- keyword matching
        check(MemoryLogic.matches("우유 사기", dec21_1430, "우유"), "text keyword");
        check(MemoryLogic.matches("Milk 사기", dec21_1430, "milk"), "case-insensitive keyword");
        check(MemoryLogic.matches("우유 사기", dec21_1430, "  "), "blank query matches all");
        check(MemoryLogic.matches("우유 사기", dec21_1430, null), "null query matches all");
        check(!MemoryLogic.matches("우유 사기", dec21_1430, "빵"), "missing keyword");

        // multi-token AND across text + date
        check(MemoryLogic.matches("우유 사기", dec21_1430, "우유 12-21"), "text + MM-dd");
        check(MemoryLogic.matches("우유 사기", dec21_1430, "2026-12-21 사기"), "full date + text");
        check(!MemoryLogic.matches("우유 사기", dec21_1430, "우유 12-20"), "wrong date fails");
        check(!MemoryLogic.matches("우유 사기", dec21_1430, "우유 빵"), "one missing token fails");

        // ---------------- date / time matching spellings
        check(MemoryLogic.matches("메모", dec21_1430, "2026-12-21"), "yyyy-MM-dd");
        check(MemoryLogic.matches("메모", dec21_1430, "12-21"), "MM-dd");
        check(MemoryLogic.matches("메모", dec21_1430, "12.21"), "MM.dd");
        check(MemoryLogic.matches("메모", dec21_1430, "2026.12.21"), "yyyy.MM.dd");
        check(MemoryLogic.matches("메모", dec21_1430, "12월 21일"), "M월 d일");
        check(MemoryLogic.matches("메모", dec21_1430, "14:30"), "HH:mm");
        check(!MemoryLogic.matches("메모", dec20_2130, "12-21"), "other day fails");
        check(MemoryLogic.matches("", dec20_2130, "21:30"), "empty text still matches time");

        // ---------------- filter preserves order
        List<Entry> all = new ArrayList<>();
        all.add(new Entry("우유 사기", "", dec21_1430));
        all.add(new Entry("오후 3시 약속", "content://photo/1", dec21_0905));
        all.add(new Entry("우유 빵 사기", "content://photo/2", dec20_2130));

        check(MemoryLogic.filter(all, "").size() == 3, "blank returns all");
        List<Entry> milk = MemoryLogic.filter(all, "우유");
        check(milk.size() == 2, "two milk entries: " + milk.size());
        check("우유 사기".equals(milk.get(0).text) && "우유 빵 사기".equals(milk.get(1).text), "order preserved");
        List<Entry> milkToday = MemoryLogic.filter(all, "우유 12-21");
        check(milkToday.size() == 1 && "우유 사기".equals(milkToday.get(0).text), "combined text+date filter");
        check(MemoryLogic.filter(null, "우유").isEmpty(), "null list -> empty");
        check(MemoryLogic.filter(all, "없는말").isEmpty(), "no match -> empty");

        // ---------------- markdown export
        String md = MemoryLogic.exportMarkdown(all, dec21_1430);
        check(md.startsWith("# AI Glass 기억 내보내기"), "export header: " + md.substring(0, Math.min(30, md.length())));
        check(md.contains("- 기억 개수: 3"), "export count line");
        check(md.contains("- 내보낸 시각: " + MemoryLogic.dateKey(dec21_1430) + " 14:30"), "export timestamp line");
        String d21 = MemoryLogic.dateKey(dec21_1430);
        String d20 = MemoryLogic.dateKey(dec20_2130);
        check(md.contains("## " + d21), "date section today");
        check(md.contains("## " + d20), "date section previous day");
        check(md.contains("- **14:30** 우유 사기"), "entry time + text");
        check(md.contains("- **21:30** 우유 빵 사기"), "second entry text");
        check(md.contains("  - 사진: content://photo/1"), "photo line for entry with image");
        check(!md.contains("사진: \n") && !md.contains("  - 사진: \n"), "no empty photo line");
        // Date headings appear once per date and in order
        check(md.indexOf("## " + d21) < md.indexOf("## " + d20), "date groups ordered as given");
        int occurrences = md.split("## " + d21, -1).length - 1;
        check(occurrences == 1, "single heading for same date: " + occurrences);
        // Multiline memory keeps indentation
        List<Entry> multi = new ArrayList<>();
        multi.add(new Entry("첫줄\n둘째줄", "", dec21_0905));
        String mdMulti = MemoryLogic.exportMarkdown(multi, dec21_0905);
        check(mdMulti.contains("- **09:05** 첫줄\n  둘째줄"), "multiline memory formatted: [" + mdMulti + "]");

        // empty export
        String empty = MemoryLogic.exportMarkdown(new ArrayList<>(), dec21_1430);
        check(empty.contains("- 기억 개수: 0") && empty.contains("기억 없음"), "empty export message");
        String nullExport = MemoryLogic.exportMarkdown(null, dec21_1430);
        check(nullExport.contains("- 기억 개수: 0"), "null export safe");

        System.out.println("MemoryLogicTest OK");
    }
}
