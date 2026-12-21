package com.way2789.aiglass.ai;

import com.way2789.aiglass.core.GeminiApiJson;

/** v1.7: one bubble in the API-mode chat list (user or Gemini). */
public class ChatMessage {

    public static final int ROLE_USER = 0;
    public static final int ROLE_GEMINI = 1;

    public int role;
    public String text;
    public String photoUri;
    public String latencyLabel;
    public boolean pending;
    public long createdAt;

    public static ChatMessage user(String text, String photoUri) {
        ChatMessage m = new ChatMessage();
        m.role = ROLE_USER;
        m.text = text == null ? "" : text;
        m.photoUri = photoUri;
        m.createdAt = System.currentTimeMillis();
        return m;
    }

    public static ChatMessage geminiPending() {
        ChatMessage m = new ChatMessage();
        m.role = ROLE_GEMINI;
        m.text = "생각 중…";
        m.pending = true;
        m.createdAt = System.currentTimeMillis();
        return m;
    }

    public static ChatMessage gemini(String text, long latencyMs) {
        ChatMessage m = new ChatMessage();
        m.role = ROLE_GEMINI;
        m.text = text == null ? "" : text;
        m.latencyLabel = GeminiApiJson.formatLatencyMs(latencyMs);
        m.createdAt = System.currentTimeMillis();
        return m;
    }
}
