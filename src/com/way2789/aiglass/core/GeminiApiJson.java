package com.way2789.aiglass.core;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

/**
 * Pure-Java Gemini REST API (generativelanguage.googleapis.com/v1beta) JSON builder / parser.
 * No android.* imports — host-JVM testable (test/GeminiApiJsonTest.java).
 *
 * v1.7: request body carries system_instruction, the recent 8-turn text history, the current turn's
 * inline_data (base64 JPEG) + text, and generation_config. Response text, block reason and error
 * payloads are parsed with Android's built-in org.json.
 */
public final class GeminiApiJson {

    public static final String API_BASE = "https://generativelanguage.googleapis.com/v1beta/models/";
    public static final String DEFAULT_MODEL_ID = "gemini-2.5-flash";
    public static final int MAX_HISTORY_TURNS = 8;
    public static final double TEMPERATURE = 0.4;
    public static final double TOP_P = 0.95;
    public static final int MAX_OUTPUT_TOKENS = 2048;
    public static final String DEFAULT_IMAGE_PROMPT = "이 사진에 무엇이 보이는지 한국어로 짧게 설명해 줘.";

    private GeminiApiJson() {
    }

    /** One text turn of API conversation history ("user" or "model"). */
    public static final class Turn {
        public final String role;
        public final String text;

        public Turn(String role, String text) {
            this.role = normalizeRole(role);
            this.text = text == null ? "" : text.trim();
        }
    }

    public static String normalizeRole(String role) {
        if (role == null) return "user";
        String r = role.trim().toLowerCase(Locale.ROOT);
        if (r.equals("model") || r.equals("assistant") || r.equals("gemini") || r.equals("ai")) {
            return "model";
        }
        return "user";
    }

    /** Trim and strip an optional "models/" prefix. Returns DEFAULT_MODEL_ID when blank. */
    public static String normalizeModelId(String modelId) {
        if (modelId == null) return DEFAULT_MODEL_ID;
        String id = modelId.trim();
        while (id.startsWith("models/")) id = id.substring("models/".length());
        if (id.isEmpty()) return DEFAULT_MODEL_ID;
        return id;
    }

    /** Model IDs may contain letters, digits, '.', '_' and '-' (e.g. gemini-2.5-flash). */
    public static boolean isValidModelId(String modelId) {
        if (modelId == null) return false;
        String id = modelId.trim();
        if (id.isEmpty() || id.length() > 100) return false;
        if (id.startsWith("models/") || id.endsWith("/")) return false;
        char first = id.charAt(0);
        if (!Character.isLetterOrDigit(first)) return false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    /** POST endpoint: https://generativelanguage.googleapis.com/v1beta/models/{modelId}:generateContent */
    public static String buildEndpoint(String modelId) {
        String id = normalizeModelId(modelId);
        if (!isValidModelId(id)) {
            throw new IllegalArgumentException("Invalid Gemini model id: " + modelId);
        }
        return API_BASE + id + ":generateContent";
    }

    /**
     * Build the generateContent request JSON.
     *
     * @param systemPrompt optional system_instruction text
     * @param history      past turns (only the last MAX_HISTORY_TURNS text turns are sent)
     * @param prompt       current user text prompt
     * @param base64Jpeg   optional current-turn JPEG image as base64 (Base64.NO_WRAP)
     */
    public static String buildRequestJson(String systemPrompt, List<Turn> history,
                                          String prompt, String base64Jpeg) {
        try {
            JSONObject root = new JSONObject();

            String system = systemPrompt == null ? "" : systemPrompt.trim();
            if (!system.isEmpty()) {
                JSONObject part = new JSONObject().put("text", system);
                JSONArray parts = new JSONArray().put(part);
                root.put("system_instruction", new JSONObject().put("parts", parts));
            }

            JSONArray contents = new JSONArray();
            if (history != null) {
                int start = Math.max(0, history.size() - MAX_HISTORY_TURNS);
                for (int i = start; i < history.size(); i++) {
                    Turn turn = history.get(i);
                    if (turn == null || turn.text.trim().isEmpty()) continue;
                    JSONObject part = new JSONObject().put("text", turn.text.trim());
                    JSONObject entry = new JSONObject()
                            .put("role", normalizeRole(turn.role))
                            .put("parts", new JSONArray().put(part));
                    contents.put(entry);
                }
            }

            String image = base64Jpeg == null ? "" : base64Jpeg.trim();
            JSONArray userParts = new JSONArray();
            if (!image.isEmpty()) {
                JSONObject inline = new JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", image);
                userParts.put(new JSONObject().put("inline_data", inline));
            }
            String text = prompt == null ? "" : prompt.trim();
            if (text.isEmpty() && image.isEmpty()) text = DEFAULT_IMAGE_PROMPT;
            if (text.isEmpty() && !image.isEmpty()) text = DEFAULT_IMAGE_PROMPT;
            if (!text.isEmpty()) userParts.put(new JSONObject().put("text", text));
            contents.put(new JSONObject().put("role", "user").put("parts", userParts));

            root.put("contents", contents);
            root.put("generation_config", new JSONObject()
                    .put("temperature", TEMPERATURE)
                    .put("topP", TOP_P)
                    .put("maxOutputTokens", MAX_OUTPUT_TOKENS));
            return root.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to build Gemini request JSON", e);
        }
    }

    /** Extract concatenated model response text from a generateContent response. "" when absent. */
    public static String extractText(String json) {
        if (json == null || json.trim().isEmpty()) return "";
        try {
            JSONObject root = new JSONObject(json);
            JSONArray candidates = array(root, "candidates");
            JSONObject first = candidates == null ? null : candidates.optJSONObject(0);
            JSONObject content = object(first, "content");
            JSONArray parts = array(content, "parts");
            if (parts == null || parts.length() == 0) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                JSONObject part = parts.optJSONObject(i);
                if (part == null) continue;
                if (part.optBoolean("thought", false)) continue; // skip thinking parts
                String t = part.optString("text", "");
                if (!t.isEmpty()) sb.append(t);
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    /** Block reason (promptFeedback.blockReason or non-STOP candidate finishReason), or "" when none. */
    public static String extractBlockReason(String json) {
        if (json == null || json.trim().isEmpty()) return "";
        try {
            JSONObject root = new JSONObject(json);
            JSONObject feedback = object(root, "promptFeedback");
            if (feedback != null) {
                String reason = feedback.optString("blockReason", "");
                if (!reason.isEmpty()) return reason;
            }
            JSONArray candidates = array(root, "candidates");
            JSONObject first = candidates == null ? null : candidates.optJSONObject(0);
            if (first != null) {
                String finish = first.optString("finishReason", "");
                if (!finish.isEmpty() && !"STOP".equalsIgnoreCase(finish)) return finish;
            }
            return "";
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Turn an HTTP error payload ({"error":{"code":..,"message":..,"status":..}}) into a short
     * Korean user-facing error message that always carries the HTTP code.
     */
    public static String parseError(String json, int httpCode) {
        String message = "";
        String status = "";
        int bodyCode = 0;
        if (json != null && !json.trim().isEmpty()) {
            try {
                JSONObject root = new JSONObject(json);
                JSONObject error = object(root, "error");
                if (error != null) {
                    message = error.optString("message", "").trim();
                    status = error.optString("status", "").trim();
                    bodyCode = error.optInt("code", 0);
                }
            } catch (Exception ignored) {
            }
        }
        int code = httpCode > 0 ? httpCode : bodyCode;
        String label;
        if (code == 400) {
            label = "API 요청 오류";
        } else if (code == 401 || code == 403) {
            label = "API 인증 오류";
        } else if (code == 404) {
            label = "모델 또는 엔드포인트 없음";
        } else if (code == 429) {
            label = "API 할당량/속도 제한";
        } else if (code >= 500) {
            label = "Gemini 서버 오류";
        } else {
            label = "API 오류";
        }
        StringBuilder sb = new StringBuilder(label);
        if (code > 0) sb.append(" (").append(code).append(")");
        if (!message.isEmpty()) {
            sb.append(": ").append(message);
            if (!status.isEmpty()) sb.append(" [").append(status).append("]");
        } else if (!status.isEmpty()) {
            sb.append(": ").append(status);
        }
        return sb.toString();
    }

    /** "1.1s" style latency badge text. */
    public static String formatLatencyMs(long ms) {
        return String.format(Locale.US, "%.1fs", Math.max(0L, ms) / 1000.0);
    }

    private static JSONObject object(JSONObject parent, String key) {
        if (parent == null) return null;
        Object v = parent.opt(key);
        return v instanceof JSONObject ? (JSONObject) v : null;
    }

    private static JSONArray array(JSONObject parent, String key) {
        if (parent == null) return null;
        Object v = parent.opt(key);
        return v instanceof JSONArray ? (JSONArray) v : null;
    }
}
