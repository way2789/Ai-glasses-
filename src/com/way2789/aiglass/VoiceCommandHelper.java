package com.way2789.aiglass;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.Locale;

public class VoiceCommandHelper {

    public enum CommandType {
        REMEMBER,
        DESCRIBE,
        TRANSLATE,
        RECOGNIZE,
        UNKNOWN
    }

    public interface VoiceListener {
        void onListeningState(boolean listening, String message);
        void onCommandParsed(CommandType type, String rawText, String payload);
        void onError(String errorMessage);
    }

    private final Context context;
    private final VoiceListener listener;
    private SpeechRecognizer recognizer;
    private boolean isListening = false;

    public VoiceCommandHelper(Context context, VoiceListener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public boolean isAvailable() {
        return SpeechRecognizer.isRecognitionAvailable(context);
    }

    public boolean isListening() {
        return isListening;
    }

    public void startListening() {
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
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);

        try {
            isListening = true;
            recognizer.startListening(intent);
            if (listener != null) {
                listener.onListeningState(true, "듣고 있어요... (예: '이 앞에 뭐 있어', '번역해 줘', '기억해 ...')");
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
            CommandType type = parseType(text);
            String payload = extractRememberPayload(text);
            if (listener != null) {
                listener.onCommandParsed(type, text, payload);
            }
        }

        @Override public void onPartialResults(Bundle partialResults) {}
        @Override public void onEvent(int eventType, Bundle params) {}
    };

    private CommandType parseType(String text) {
        if (text.contains("기억해") || text.contains("메모")) {
            return CommandType.REMEMBER;
        }
        if (text.contains("번역")) {
            return CommandType.TRANSLATE;
        }
        if (text.contains("적혀") || text.contains("글자") || text.contains("사물")) {
            return CommandType.RECOGNIZE;
        }
        if (text.contains("앞에") || text.contains("뭐야") || text.contains("설명")) {
            return CommandType.DESCRIBE;
        }
        return CommandType.UNKNOWN;
    }

    private String extractRememberPayload(String text) {
        return text.replace("기억해줘", "")
                .replace("기억해 줘", "")
                .replace("기억해", "")
                .replace("메모해줘", "")
                .replace("메모해 줘", "")
                .replace("메모", "")
                .trim();
    }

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
