package com.way2789.aiglass.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.way2789.aiglass.core.GeminiApiJson;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * v1.7: persistent configuration for the Gemini REST API mode.
 *
 * The API key is encrypted with an AndroidKeyStore AES/GCM/NoPadding key (built into minSdk 28) and
 * never stored in plain SharedPreferences. The remaining settings (AiMode, modelId, systemPrompt,
 * WebView desktop UA toggle) live in normal prefs.
 */
public class ApiConfigStore {

    public enum AiMode { WEBVIEW, API }

    public static final String DEFAULT_MODEL_ID = GeminiApiJson.DEFAULT_MODEL_ID;
    public static final String DEFAULT_SYSTEM_PROMPT =
            "너는 스마트 안경 'AI Glass Companion'의 음성 비서다. 사용자가 보낸 사진과 질문을 보고 "
                    + "한국어로 짧고 정확하게 답한다. 위험 요소가 보이면 먼저 경고한다.";
    public static final String[] MODEL_PRESETS = {
            "gemini-2.5-flash",
            "gemini-2.5-pro",
            "gemini-2.0-flash"
    };

    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "aiglass_gemini_api_key_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    private static final String PREFS_CONFIG = "aiglass_ai_config";
    private static final String PREFS_SECURE = "aiglass_ai_secure";
    private static final String K_MODE = "ai_mode";
    private static final String K_MODEL = "model_id";
    private static final String K_SYSTEM_PROMPT = "system_prompt";
    private static final String K_DESKTOP_UA = "webview_desktop_ua";
    private static final String K_API_KEY_CIPHER = "api_key_cipher";
    private static final String K_API_KEY_IV = "api_key_iv";

    private final SharedPreferences configPrefs;
    private final SharedPreferences securePrefs;

    public ApiConfigStore(Context context) {
        Context app = context.getApplicationContext();
        configPrefs = app.getSharedPreferences(PREFS_CONFIG, Context.MODE_PRIVATE);
        securePrefs = app.getSharedPreferences(PREFS_SECURE, Context.MODE_PRIVATE);
    }

    public synchronized AiMode getMode() {
        String raw = configPrefs.getString(K_MODE, AiMode.WEBVIEW.name());
        try {
            return AiMode.valueOf(raw);
        } catch (Exception e) {
            return AiMode.WEBVIEW;
        }
    }

    public synchronized void setMode(AiMode mode) {
        configPrefs.edit().putString(K_MODE, (mode == null ? AiMode.WEBVIEW : mode).name()).apply();
    }

    public synchronized String getModelId() {
        String id = configPrefs.getString(K_MODEL, DEFAULT_MODEL_ID);
        String normalized = GeminiApiJson.normalizeModelId(id);
        return GeminiApiJson.isValidModelId(normalized) ? normalized : DEFAULT_MODEL_ID;
    }

    public synchronized void setModelId(String modelId) {
        configPrefs.edit().putString(K_MODEL, GeminiApiJson.normalizeModelId(modelId)).apply();
    }

    public synchronized String getSystemPrompt() {
        String prompt = configPrefs.getString(K_SYSTEM_PROMPT, "");
        if (prompt == null || prompt.trim().isEmpty()) return DEFAULT_SYSTEM_PROMPT;
        return prompt.trim();
    }

    public synchronized void setSystemPrompt(String systemPrompt) {
        configPrefs.edit().putString(K_SYSTEM_PROMPT, systemPrompt == null ? "" : systemPrompt.trim()).apply();
    }

    public synchronized boolean isDesktopUaEnabled() {
        return configPrefs.getBoolean(K_DESKTOP_UA, false);
    }

    public synchronized void setDesktopUaEnabled(boolean enabled) {
        configPrefs.edit().putBoolean(K_DESKTOP_UA, enabled).apply();
    }

    public synchronized boolean hasApiKey() {
        String cipher = securePrefs.getString(K_API_KEY_CIPHER, "");
        return cipher != null && !cipher.isEmpty();
    }

    /** Encrypt and persist the API key with AndroidKeyStore AES/GCM. Returns false on failure. */
    public synchronized boolean saveApiKey(String apiKey) {
        if (apiKey == null || apiKey.trim().isEmpty()) return false;
        try {
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] encrypted = cipher.doFinal(apiKey.trim().getBytes("UTF-8"));
            securePrefs.edit()
                    .putString(K_API_KEY_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                    .putString(K_API_KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                    .apply();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Decrypt the stored API key. Returns "" when none is saved or decryption fails. */
    public synchronized String getApiKey() {
        String cipherText = securePrefs.getString(K_API_KEY_CIPHER, "");
        String ivText = securePrefs.getString(K_API_KEY_IV, "");
        if (cipherText == null || cipherText.isEmpty() || ivText == null || ivText.isEmpty()) return "";
        try {
            byte[] encrypted = Base64.decode(cipherText, Base64.NO_WRAP);
            byte[] iv = Base64.decode(ivText, Base64.NO_WRAP);
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plain = cipher.doFinal(encrypted);
            return new String(plain, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    public synchronized void clearApiKey() {
        securePrefs.edit().remove(K_API_KEY_CIPHER).remove(K_API_KEY_IV).apply();
    }

    private SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(ANDROID_KEYSTORE);
        keyStore.load(null);
        if (keyStore.containsAlias(KEY_ALIAS)) {
            java.security.Key existing = keyStore.getKey(KEY_ALIAS, null);
            if (existing instanceof SecretKey) return (SecretKey) existing;
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build();
        generator.init(spec);
        return generator.generateKey();
    }
}
