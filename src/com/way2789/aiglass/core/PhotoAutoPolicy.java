package com.way2789.aiglass.core;

/**
 * v1.3 photo auto-forward policy (pure Java, host-JVM testable).
 *
 * A new photo (phone camera or BLE glasses transfer) is forwarded automatically to the resident
 * in-app Gemini according to this mode. Default is AUTO_DESCRIBE.
 */
public final class PhotoAutoPolicy {

    public enum Mode {
        OFF,
        AUTO_DESCRIBE,
        AUTO_TRANSLATE
    }

    private PhotoAutoPolicy() {
    }

    public static Mode fromName(String name) {
        if (name == null) return Mode.AUTO_DESCRIBE;
        try {
            return Mode.valueOf(name.trim());
        } catch (Exception e) {
            return Mode.AUTO_DESCRIBE;
        }
    }

    /** Cycle order on the toggle: 끄기 -> 자동 설명 -> 자동 번역 -> 끄기 */
    public static Mode next(Mode current) {
        if (current == Mode.OFF) return Mode.AUTO_DESCRIBE;
        if (current == Mode.AUTO_DESCRIBE) return Mode.AUTO_TRANSLATE;
        return Mode.OFF;
    }

    public static String label(Mode mode) {
        if (mode == Mode.OFF) return "끄기";
        if (mode == Mode.AUTO_TRANSLATE) return "자동 번역";
        return "자동 설명";
    }

    public static boolean shouldAutoSend(Mode mode) {
        return mode != null && mode != Mode.OFF;
    }

    /** Prompt key used by MainActivity to choose the Gemini photo prompt. */
    public static String promptKey(Mode mode) {
        if (mode == Mode.AUTO_TRANSLATE) return "TRANSLATE";
        if (mode == Mode.AUTO_DESCRIBE) return "DESCRIBE";
        return "NONE";
    }
}
