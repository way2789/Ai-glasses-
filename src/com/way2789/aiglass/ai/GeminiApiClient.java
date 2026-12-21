package com.way2789.aiglass.ai;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.way2789.aiglass.core.GeminiApiJson;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * v1.7: direct Gemini REST API client (generativelanguage.googleapis.com/v1beta/models/{id}:generateContent).
 *
 * Runs on a background thread, reads the encrypted API key / model / system prompt from
 * ApiConfigStore, encodes an optional photo with ImageEncoder, sends system_instruction + last
 * 8-turn text history + current inline_data/text turn, and posts the parsed text with measured
 * latencyMs back on the main thread.
 */
public final class GeminiApiClient {

    public interface Callback {
        void onSuccess(String text, long latencyMs);

        void onError(String message, long latencyMs);
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 60_000;

    private GeminiApiClient() {
    }

    public static void generate(Context context, String prompt, Uri photoUri,
                                List<GeminiApiJson.Turn> history, Callback callback) {
        if (context == null || callback == null) return;
        final Context app = context.getApplicationContext();
        final List<GeminiApiJson.Turn> historySnapshot =
                history == null ? new ArrayList<>() : new ArrayList<>(history);
        final String safePrompt = prompt == null ? "" : prompt.trim();
        EXECUTOR.execute(() -> runRequest(app, safePrompt, photoUri, historySnapshot, callback));
    }

    private static void runRequest(Context app, String prompt, Uri photoUri,
                                   List<GeminiApiJson.Turn> history, Callback callback) {
        long start = System.currentTimeMillis();
        HttpURLConnection conn = null;
        try {
            ApiConfigStore config = new ApiConfigStore(app);
            String apiKey = config.getApiKey();
            if (apiKey == null || apiKey.trim().isEmpty()) {
                postError(callback, "API 키가 설정되지 않았습니다. ⚙ 설정에서 입력하세요.", start);
                return;
            }
            String modelId = config.getModelId();
            if (!GeminiApiJson.isValidModelId(modelId)) {
                postError(callback, "모델 ID가 올바르지 않습니다: " + modelId, start);
                return;
            }
            String systemPrompt = config.getSystemPrompt();

            String base64Jpeg = null;
            if (photoUri != null) {
                try {
                    base64Jpeg = ImageEncoder.encodeUriToBase64(app, photoUri);
                } catch (Exception e) {
                    postError(callback, "사진을 준비하지 못했습니다: " + e.getMessage(), start);
                    return;
                }
            }

            String body = GeminiApiJson.buildRequestJson(systemPrompt, history, prompt, base64Jpeg);
            String endpoint = GeminiApiJson.buildEndpoint(modelId);
            URL url = new URL(endpoint);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setDoInput(true);
            conn.setUseCaches(false);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("x-goog-api-key", apiKey.trim());

            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
                os.flush();
            }

            int code = conn.getResponseCode();
            InputStream stream = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String responseBody = readAll(stream);
            long elapsed = System.currentTimeMillis() - start;

            if (code >= 200 && code < 300) {
                String text = GeminiApiJson.extractText(responseBody);
                if (text == null || text.trim().isEmpty()) {
                    String reason = GeminiApiJson.extractBlockReason(responseBody);
                    if (reason != null && !reason.isEmpty()) {
                        postError(callback, "응답이 차단되었습니다 (" + reason + ")", elapsed);
                    } else {
                        postError(callback, "Gemini가 빈 응답을 보냈습니다.", elapsed);
                    }
                    return;
                }
                postSuccess(callback, text.trim(), elapsed);
            } else {
                postError(callback, GeminiApiJson.parseError(responseBody, code), elapsed);
            }
        } catch (Exception e) {
            String msg = e.getMessage();
            if (msg == null || msg.trim().isEmpty()) msg = e.getClass().getSimpleName();
            postError(callback, "네트워크 오류: " + msg, start);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream stream) throws Exception {
        if (stream == null) return "";
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static void postSuccess(final Callback callback, final String text, final long start) {
        final long latency = Math.max(0L, System.currentTimeMillis() - start);
        MAIN.post(() -> callback.onSuccess(text, latency));
    }

    private static void postError(final Callback callback, final String message, final long start) {
        final long latency = Math.max(0L, System.currentTimeMillis() - start);
        MAIN.post(() -> callback.onError(message, latency));
    }
}
