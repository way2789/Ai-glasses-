package com.way2789.aiglass;

import android.content.Context;

import com.way2789.aiglass.core.RoutineLogic;
import com.way2789.aiglass.core.RoutineLogic.RoutineItem;

import org.json.JSONArray;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.UUID;

/**
 * v1.4 routine persistence (filesDir/routines.json).
 * Serialization/deserialization rules live in the pure-Java {@link RoutineLogic}.
 * The three default sample routines are seeded once, when the file does not exist yet.
 */
public class RoutineStore {

    private static final String FILE_NAME = "routines.json";
    private final File storageFile;

    public RoutineStore(Context context) {
        this.storageFile = new File(context.getFilesDir(), FILE_NAME);
    }

    public synchronized List<RoutineItem> loadAll() {
        if (!storageFile.exists()) {
            Calendar now = Calendar.getInstance();
            List<RoutineItem> seeded = RoutineLogic.seedForNow(
                    RoutineLogic.todayKey(now.getTimeInMillis()),
                    now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE));
            saveAll(seeded);
            return seeded;
        }
        List<RoutineItem> list = new ArrayList<>();
        try (FileInputStream fis = new FileInputStream(storageFile);
             InputStreamReader isr = new InputStreamReader(fis, StandardCharsets.UTF_8);
             BufferedReader br = new BufferedReader(isr)) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
            String text = sb.toString().trim();
            if (!text.isEmpty()) {
                list = RoutineLogic.parseRoutines(text);
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public synchronized void saveAll(List<RoutineItem> items) {
        JSONArray array = RoutineLogic.toJsonArray(items);
        try (FileOutputStream fos = new FileOutputStream(storageFile, false)) {
            fos.write(array.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    public synchronized RoutineItem add(RoutineItem item) {
        if (item == null) return null;
        List<RoutineItem> items = loadAll();
        if (item.id == null || item.id.trim().isEmpty() || RoutineLogic.findById(items, item.id) != null) {
            item.id = UUID.randomUUID().toString();
        }
        items.add(item);
        saveAll(items);
        return item;
    }

    public synchronized boolean deleteById(String id) {
        if (id == null) return false;
        List<RoutineItem> items = loadAll();
        boolean removed = false;
        for (int i = 0; i < items.size(); i++) {
            if (id.equals(items.get(i).id)) {
                items.remove(i);
                removed = true;
                break;
            }
        }
        if (removed) saveAll(items);
        return removed;
    }

    public synchronized boolean setEnabled(String id, boolean enabled) {
        List<RoutineItem> items = loadAll();
        RoutineItem item = RoutineLogic.findById(items, id);
        if (item == null) return false;
        item.enabled = enabled;
        saveAll(items);
        return true;
    }

    /** 켜기/끄기 토글. 새 enabled 상태를 반환한다. */
    public synchronized boolean toggle(String id) {
        List<RoutineItem> items = loadAll();
        RoutineItem item = RoutineLogic.findById(items, id);
        if (item == null) return false;
        item.enabled = !item.enabled;
        saveAll(items);
        return item.enabled;
    }

    public synchronized boolean markExecutedToday(String id, String todayKey) {
        List<RoutineItem> items = loadAll();
        RoutineItem item = RoutineLogic.findById(items, id);
        if (item == null) return false;
        item.markRun(todayKey);
        saveAll(items);
        return true;
    }

    public synchronized RoutineItem findById(String id) {
        return RoutineLogic.findById(loadAll(), id);
    }
}
