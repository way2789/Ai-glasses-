package com.way2789.aiglass;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class MemoryStore {

    public static class MemoryItem {
        public final String id;
        public final String text;
        public final String imagePath;
        public final long createdAt;

        public MemoryItem(String id, String text, String imagePath, long createdAt) {
            this.id = id;
            this.text = text;
            this.imagePath = imagePath;
            this.createdAt = createdAt;
        }

        public String formattedTime() {
            return new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                    .format(new Date(createdAt));
        }

        @Override
        public String toString() {
            String tag = (imagePath != null && !imagePath.isEmpty()) ? " [사진]" : "";
            return "[" + formattedTime() + "]" + tag + " " + text;
        }
    }

    private static final String FILE_NAME = "memories.json";
    private final File storageFile;

    public MemoryStore(Context context) {
        this.storageFile = new File(context.getFilesDir(), FILE_NAME);
    }

    public synchronized MemoryItem add(String text, String imagePath) {
        List<MemoryItem> items = loadAll();
        MemoryItem item = new MemoryItem(
                UUID.randomUUID().toString(),
                text == null ? "" : text.trim(),
                imagePath == null ? "" : imagePath,
                System.currentTimeMillis()
        );
        items.add(0, item);
        saveAll(items);
        return item;
    }

    public synchronized boolean deleteById(String id) {
        List<MemoryItem> items = loadAll();
        boolean removed = false;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id.equals(id)) {
                items.remove(i);
                removed = true;
                break;
            }
        }
        if (removed) {
            saveAll(items);
        }
        return removed;
    }

    public synchronized List<MemoryItem> search(String query) {
        List<MemoryItem> all = loadAll();
        if (query == null || query.trim().isEmpty()) {
            return all;
        }
        String q = query.trim().toLowerCase(Locale.getDefault());
        List<MemoryItem> result = new ArrayList<>();
        for (MemoryItem item : all) {
            if (item.text.toLowerCase(Locale.getDefault()).contains(q)) {
                result.add(item);
            }
        }
        return result;
    }

    public synchronized List<MemoryItem> loadAll() {
        List<MemoryItem> list = new ArrayList<>();
        if (!storageFile.exists()) {
            return list;
        }
        try (FileInputStream fis = new FileInputStream(storageFile);
             InputStreamReader isr = new InputStreamReader(fis, StandardCharsets.UTF_8);
             BufferedReader br = new BufferedReader(isr)) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
            JSONArray array = new JSONArray(sb.toString());
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                list.add(new MemoryItem(
                        obj.optString("id"),
                        obj.optString("text"),
                        obj.optString("imagePath"),
                        obj.optLong("createdAt")
                ));
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private void saveAll(List<MemoryItem> items) {
        JSONArray array = new JSONArray();
        try {
            for (MemoryItem item : items) {
                JSONObject obj = new JSONObject();
                obj.put("id", item.id);
                obj.put("text", item.text);
                obj.put("imagePath", item.imagePath);
                obj.put("createdAt", item.createdAt);
                array.put(obj);
            }
            try (FileOutputStream fos = new FileOutputStream(storageFile, false)) {
                fos.write(array.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }
}
