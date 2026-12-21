package com.way2789.aiglass.core;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * v1.5 pure-Java memory search & export logic (host-JVM testable).
 *
 *  - matches()  : real-time filter over content + date + time (multi-token AND, case-insensitive).
 *                 Example queries: "우유", "12-21 우유", "2026-12-21", "14:30".
 *  - filter()   : filtered copy preserving the newest-first order.
 *  - exportMarkdown() : clean markdown export grouped by date (YYYY-MM-DD),
 *                       ready to share / copy / save.
 */
public final class MemoryLogic {

    public static class Entry {
        public final String text;
        public final String imagePath;
        public final long createdAt;

        public Entry(String text, String imagePath, long createdAt) {
            this.text = text == null ? "" : text;
            this.imagePath = imagePath == null ? "" : imagePath;
            this.createdAt = createdAt;
        }
    }

    private MemoryLogic() {
    }

    public static String dateKey(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(millis));
    }

    public static String timeKey(long millis) {
        return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(millis));
    }

    /** Combined lowercase haystack: text + every date/time spelling a user may type. */
    public static String searchHaystack(String text, long createdAt) {
        Date d = new Date(createdAt);
        String body = text == null ? "" : text;
        StringBuilder sb = new StringBuilder(body.toLowerCase(Locale.ROOT));
        sb.append(' ').append(new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(d)); // 2026-12-21
        sb.append(' ').append(new SimpleDateFormat("yyyy.MM.dd", Locale.US).format(d)); // 2026.12.21
        sb.append(' ').append(new SimpleDateFormat("yyyy/MM/dd", Locale.US).format(d)); // 2026/12/21
        sb.append(' ').append(new SimpleDateFormat("MM-dd", Locale.US).format(d));      // 12-21
        sb.append(' ').append(new SimpleDateFormat("MM.dd", Locale.US).format(d));      // 12.21
        sb.append(' ').append(new SimpleDateFormat("MM/dd", Locale.US).format(d));      // 12/21
        sb.append(' ').append(new SimpleDateFormat("M월 d일", Locale.US).format(d));    // 12월 21일
        sb.append(' ').append(new SimpleDateFormat("HH:mm", Locale.US).format(d));      // 14:30
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /**
     * True when every whitespace-separated query token appears in the text or its date/time.
     * A blank query matches everything.
     */
    public static boolean matches(String text, long createdAt, String query) {
        if (query == null || query.trim().isEmpty()) return true;
        String haystack = searchHaystack(text, createdAt);
        String[] tokens = query.trim().toLowerCase(Locale.ROOT).split("\\s+");
        for (String token : tokens) {
            if (token.isEmpty()) continue;
            if (!haystack.contains(token)) return false;
        }
        return true;
    }

    public static List<Entry> filter(List<Entry> all, String query) {
        List<Entry> out = new ArrayList<>();
        if (all == null) return out;
        for (Entry entry : all) {
            if (entry == null) continue;
            if (matches(entry.text, entry.createdAt, query)) out.add(entry);
        }
        return out;
    }

    /**
     * Clean markdown export, grouped by date (newest first as given), e.g.
     *
     * # AI Glass 기억 내보내기
     *
     * - 내보낸 시각: 2026-12-21 16:30
     * - 기억 개수: 1
     *
     * ## 2026-12-21
     * - **16:05** 우유 사기
     *   - 사진: content://...
     */
    public static String exportMarkdown(List<Entry> items, long exportedAtMillis) {
        StringBuilder sb = new StringBuilder();
        sb.append("# AI Glass 기억 내보내기\n\n");
        sb.append("- 내보낸 시각: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                .format(new Date(exportedAtMillis))).append('\n');
        int count = items == null ? 0 : items.size();
        sb.append("- 기억 개수: ").append(count).append('\n');
        if (count == 0) {
            sb.append("\n- 기억 없음\n");
            return sb.toString();
        }
        String currentDate = null;
        for (Entry entry : items) {
            if (entry == null) continue;
            String date = dateKey(entry.createdAt);
            if (!date.equals(currentDate)) {
                currentDate = date;
                sb.append("\n## ").append(date).append('\n');
            }
            String text = entry.text == null ? "" : entry.text.replace("\r\n", "\n").replace('\r', '\n').trim();
            String single = text.replace("\n", "\n  ");
            sb.append("- **").append(timeKey(entry.createdAt)).append("** ").append(single).append('\n');
            if (entry.imagePath != null && !entry.imagePath.trim().isEmpty()) {
                sb.append("  - 사진: ").append(entry.imagePath.trim()).append('\n');
            }
        }
        return sb.toString();
    }
}
