package com.way2789.aiglass;

import android.content.Context;

import com.way2789.aiglass.core.QuickPromptLogic;
import com.way2789.aiglass.core.QuickPromptLogic.QuickPrompt;

import org.json.JSONArray;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * v1.5 quick prompt persistence (filesDir/quick_prompts.json).
 * Default chips are seeded once when the file does not exist yet; deleting every chip keeps an
 * empty list ("[]") instead of re-seeding.
 */
public class QuickPromptStore {

    private static final String FILE_NAME = "quick_prompts.json";
    private final File storageFile;

    public QuickPromptStore(Context context) {
        this.storageFile = new File(context.getFilesDir(), FILE_NAME);
    }

    public synchronized List<QuickPrompt> loadAll() {
        if (!storageFile.exists()) {
            List<QuickPrompt> seeded = QuickPromptLogic.defaultPrompts();
            saveAll(seeded);
            return seeded;
        }
        List<QuickPrompt> list = new ArrayList<>();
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
                list = QuickPromptLogic.parsePrompts(text);
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public synchronized void saveAll(List<QuickPrompt> items) {
        JSONArray array = QuickPromptLogic.toJsonArray(items);
        try (FileOutputStream fos = new FileOutputStream(storageFile, false)) {
            fos.write(array.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    /** Add a user chip from raw dialog input. Returns the created chip, or null when invalid/full. */
    public synchronized QuickPrompt add(String label, String prompt, boolean attachPhoto) {
        QuickPrompt item = QuickPromptLogic.createUserPrompt(label, prompt, attachPhoto);
        if (item == null) return null;
        List<QuickPrompt> items = loadAll();
        if (items.size() >= QuickPromptLogic.MAX_PROMPTS) return null;
        items.add(item);
        saveAll(items);
        return item;
    }

    public synchronized boolean deleteById(String id) {
        if (id == null) return false;
        List<QuickPrompt> items = loadAll();
        boolean removed = QuickPromptLogic.deleteById(items, id);
        if (removed) saveAll(items);
        return removed;
    }
}
