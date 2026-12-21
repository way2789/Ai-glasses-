package com.way2789.aiglass;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import com.way2789.aiglass.core.VoiceCommandRouter;

import java.util.ArrayList;
import java.util.Locale;

/**
 * v1.3 voice command helper.
 *
 * Routing lives in the pure-Java {@link VoiceCommandRouter} so it is host-JVM testable.
 * Recognized speech always becomes a command: anything that does not match a keyword command is
 * classified as {@link CommandType#GENERAL_GEMINI} and sent verbatim to the resident in-app Gemini.
 */
public class VoiceCommandHelper {

    public enum CommandType {
        REMEMBER,
        DESCRIBE,
        TRANSLATE,
        RECOGNIZE,
        ROUTINE,
        GENERAL_GEMINI
    }

    public interface VoiceListener {
        void onListeningState(boolean listening, String message);
        void onCommandParsed(CommandType type, String rawText, String payload);
        void onError(String errorMessage);
        /** v1.5 실시간 연속 번역: 최종 인식 문장 */
        void onLiveTranslateHeard(String text);
        /** v1.5 실시간 연속 번역: 아직 말하는 중인 부분 인식 텍스트 */
        void onPartialHeard(String partialText);
    }

    private final Context context;
    private final VoiceListener listener;
    private SpeechRecognizer recognizer;
    private boolean isListening = false;
    private boolean liveTranslateMode = false;

    public VoiceCommandHelper(Context context, VoiceListener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    /** Classify a recognized utterance (used by the voice listener and external audio entry points). */
    public static CommandType classify(String text) {
        return fromKind(VoiceCommandRouter.parseKind(text));
    }

    /** Command payload: REMEMBER -> memo text without keywords, TRANSLATE -> spoken content, ROUTINE -> routine name query, else raw. */
    public static String payloadFor(CommandType type, String text) {
        if (type == CommandType.REMEMBER) {
            return VoiceCommandRouter.rememberPayload(text);
        }
        if (type == CommandType.TRANSLATE) {
            return VoiceCommandRouter.translateContent(text);
        }
        if (type == CommandType.ROUTINE) {
            return VoiceCommandRouter.routineQuery(text);
        }
        return text == null ? "" : text.trim();
    }

    private static CommandType fromKind(VoiceCommandRouter.Kind kind) {
        switch (kind) {
            case REMEMBER: return CommandType.REMEMBER;
            case DESCRIBE: return CommandType.DESCRIBE;
            case TRANSLATE: return CommandType.TRANSLATE;
            case RECOGNIZE: return CommandType.RECOGNIZE;
            case ROUTINE: return CommandType.ROUTINE;
            case GENERAL_GEMINI:
            default: return CommandType.GENERAL_GEMINI;
        }
    }

    public boolean isAvailable() {
        return SpeechRecognizer.isRecognitionAvailable(context);
    }

    public boolean isListening() {
        return isListening;
    }

    /** v1.5: 켜져 있으면 인식된 모든 발화를 명령 라우팅 없이 실시간 번역으로 보낸다. */
    public void setLiveTranslateMode(boolean enabled) {
        this.liveTranslateMode = enabled;
    }

    public boolean isLiveTranslateMode() {
        return liveTranslateMode;
    }

    public void startListening() {
        if (isListening) return;
        if (!isAvailable()) {
            if (listener != null) {
                listener.onError("이 기기에서 음성 인식을 사용할 수 없습니다.");
            }
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context);
            recognizer.setRecognitionListener(recognitionListener);
        }

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.KOREAN.toLanguageTag());
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, liveTranslateMode);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);

        try {
            isListening = true;
            recognizer.startListening(intent);
            if (listener != null) {
                listener.onListeningState(true, liveTranslateMode
                        ? "실시간 번역 듣는 중... 말하면 바로 번역합니다"
                        : "듣고 있어요... (예: '이 앞에 뭐 있어', '번역해 줘', '기억해 ...', '루틴 아침 브리핑 실행', 또는 자유롭게 질문)");
            }
        } catch (Exception e) {
            isListening = false;
            if (listener != null) {
                listener.onError("음성 인식 시작 실패: " + e.getMessage());
            }
        }
    }

    public void stopListening() {
        if (recognizer != null && isListening) {
            try {
                recognizer.stopListening();
            } catch (Exception ignored) {
            }
        }
        isListening = false;
        if (listener != null) {
            listener.onListeningState(false, "음성 대기 중");
        }
    }

    public void release() {
        if (recognizer != null) {
            try {
                recognizer.destroy();
            } catch (Exception ignored) {
            }
            recognizer = null;
        }
        isListening = false;
    }

    private final RecognitionListener recognitionListener = new RecognitionListener() {
        @Override
        public void onReadyForSpeech(Bundle params) {
            if (listener != null) {
                listener.onListeningState(true, "말씀하세요...");
            }
        }

        @Override public void onBeginningOfSpeech() {}
        @Override public void onRmsChanged(float rmsdB) {}
        @Override public void onBufferReceived(byte[] buffer) {}

        @Override
        public void onEndOfSpeech() {
            isListening = false;
            if (listener != null) {
                listener.onListeningState(false, "음성 분석 중...");
            }
        }

        @Override
        public void onError(int error) {
            isListening = false;
            if (listener != null) {
                listener.onError(mapError(error));
            }
        }

        @Override
        public void onResults(Bundle results) {
            isListening = false;
            ArrayList<String> matches = results != null
                    ? results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    : null;
            if (matches == null || matches.isEmpty()) {
                if (listener != null) listener.onError("인식된 문장이 없습니다.");
                return;
            }
            String text = matches.get(0).trim();
            if (liveTranslateMode) {
                if (listener != null) listener.onLiveTranslateHeard(text);
                return;
            }
            CommandType type = classify(text);
            String payload = payloadFor(type, text);
            if (listener != null) {
                listener.onCommandParsed(type, text, payload);
            }
        }

        @Override
        public void onPartialResults(Bundle partialResults) {
            if (!liveTranslateMode || listener == null) return;
            ArrayList<String> partial = partialResults != null
                    ? partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    : null;
            if (partial == null || partial.isEmpty()) return;
            String text = partial.get(0) == null ? "" : partial.get(0).trim();
            if (!text.isEmpty()) listener.onPartialHeard(text);
        }
        @Override public void onEvent(int eventType, Bundle params) {}
    };

    private String mapError(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_AUDIO: return "오디오 입력 오류";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "마이크 권한이 필요합니다";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: return "네트워크 오류";
            case SpeechRecognizer.ERROR_NO_MATCH: return "음성을 알아듣지 못했습니다";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "음성 입력 시간이 초과되었습니다";
            default: return "음성 인식 오류 (code=" + error + ")";
        }
    }
}
