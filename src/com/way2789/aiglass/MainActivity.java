package com.way2789.aiglass;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.bluetooth.BluetoothDevice;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.webkit.WebView;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.way2789.aiglass.core.PhotoAutoPolicy;
import com.way2789.aiglass.core.ResponseTextPolicy;
import com.way2789.aiglass.core.RoutineLogic;
import com.way2789.aiglass.core.VoiceCommandRouter;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {

    public interface GlassesTransport {
        String getModeName();
        void connect();
        void disconnect();
    }

    public static class PhonePreviewTransport implements GlassesTransport {
        @Override
        public String getModeName() {
            return "Phone Preview (폰 카메라·마이크·TTS)";
        }

        @Override public void connect() {}
        @Override public void disconnect() {}
    }

    private static final int REQ_TAKE_PHOTO = 1001;
    private static final int REQ_RECORD_VIDEO = 1002;
    private static final int REQ_PERMISSIONS = 2001;

    private static final int TAB_HOME = 0;
    private static final int TAB_GEMINI = 1;
    private static final int TAB_MEMORY = 2;
    private static final int TAB_BLE = 3;
    private static final int TAB_ROUTINE = 4;

    // v1.4: 앱이 화면에 떠 있는 동안 1분 주기로 TIME 루틴을 확인한다.
    private static final long ROUTINE_CHECK_INTERVAL_MS = 60_000L;

    private static final String PREFS = "aiglass_prefs";
    private static final String KEY_VOICE_STANDBY = "voice_standby";
    private static final String KEY_PHOTO_AUTO_MODE = "photo_auto_mode";
    private static final String KEY_TTS_READ = "tts_read";
    private static final String TTS_UTTERANCE_PREFIX = "aiglass_tts_";

    private TextView tvTransportStatus;
    private TextView tvActionLog;
    private TextView tvResidentStatus;
    private ImageView ivPreview;
    private Button btnCheckUpdate;

    private View tabHome, tabGeminiWeb, tabMemory, tabBle, tabRoutine;
    private Button navHome, navWeb, navMemory, navBle, navRoutine;
    private Button btnDockPhoto, btnDockVoice, btnDockTranslate, btnDockDescribe, btnDockRecognize,
            btnDockMemory, btnDockBle, btnDockRoutine;
    private Button btnVoiceStandby, btnPhotoAutoMode, btnTtsRead;

    private WebView webGemini;

    private EditText etMemoryInput, etMemorySearch;
    private ArrayAdapter<MemoryStore.MemoryItem> memoryAdapter;
    private final List<MemoryStore.MemoryItem> currentMemories = new ArrayList<>();
    private MemoryStore memoryStore;

    private TextView tvGattUuids;
    private ArrayAdapter<String> bleAdapter;
    private final List<BluetoothDevice> bleDevices = new ArrayList<>();
    private final List<String> bleLabels = new ArrayList<>();

    // v1.4: routines
    private RoutineStore routineStore;
    private EditText etRoutineTitle, etRoutinePayload;
    private Spinner spRoutineTrigger, spRoutineAction;
    private Button btnRoutineTime, btnAddRoutine;
    private ArrayAdapter<RoutineLogic.RoutineItem> routineAdapter;
    private final List<RoutineLogic.RoutineItem> currentRoutines = new ArrayList<>();
    private int routineHour = 7;
    private int routineMinute = 30;
    private Runnable routineTickRunnable;
    private static volatile MainActivity activeInstance;

    private GlassesTransport activeTransport;
    private BleGlassesTransport bleTransport;
    private BluetoothAudioRouter audioRouter;
    private VoiceCommandHelper voiceHelper;

    private TextToSpeech tts;
    private Uri latestPhotoUri;
    private String pendingVoicePrompt;

    private boolean updateCheckRunning = false;
    private boolean updateDownloadRunning = false;
    private File pendingInstallApk;

    private MediaRecorder audioRecorder;
    private boolean isRecordingAudio = false;
    private String lastAudioPath;

    // v1.3: resident Gemini + auto voice/photo pipeline state
    private SharedPreferences prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean voiceStandbyEnabled = false;
    private boolean ttsReadEnabled = true;
    private PhotoAutoPolicy.Mode photoAutoMode = PhotoAutoPolicy.Mode.AUTO_DESCRIBE;
    private Runnable standbyRestartRunnable;
    private boolean ttsBusy = false;
    private boolean resumed = false;
    private long utteranceCounter = 0;
    private String lastSentPrompt = "";
    private String lastSpokenResponse = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        voiceStandbyEnabled = prefs.getBoolean(KEY_VOICE_STANDBY, false);
        ttsReadEnabled = prefs.getBoolean(KEY_TTS_READ, true);
        photoAutoMode = PhotoAutoPolicy.fromName(
                prefs.getString(KEY_PHOTO_AUTO_MODE, PhotoAutoPolicy.Mode.AUTO_DESCRIBE.name()));

        memoryStore = new MemoryStore(this);
        tts = new TextToSpeech(this, this);
        activeTransport = new PhonePreviewTransport();
        bleTransport = new BleGlassesTransport(this);
        audioRouter = new BluetoothAudioRouter(this);

        bindViews();
        setupNavigation();
        setupVoiceHelper();
        setupHomeActions();
        setupResidentBar();
        setupMemoryTab();
        setupBleTab();
        setupRoutineTab();
        setupUpdateUi();

        // v1.3: 응답 자동 TTS 읽기 콜백 + 상주 Gemini WebView(앱 시작과 동시에 로딩, GONE 없음)
        GeminiBridge.setResponseListener(this::onGeminiResponse);
        GeminiBridge.setupGeminiWebView(this, webGemini);

        tvTransportStatus.setText("모드: " + activeTransport.getModeName());
        updateResidentUi();
        // 기본 첫 화면: 상주 중인 Gemini WebView
        switchTab(TAB_GEMINI);
        requestAppPermissions();

        // 앱 시작 시 1회 백그라운드로 새 버전 확인
        webGemini.postDelayed(() -> checkForUpdates(true), 800);
        if (voiceStandbyEnabled) {
            maybeResumeStandby(1200);
        }

        // v1.4: 앱 시작 트리거 루틴 + 알림으로 들어온 경우 해당 루틴 실행 (TTS 초기화 후)
        mainHandler.postDelayed(() -> runEventRoutines(RoutineLogic.Trigger.ON_APP_START, "앱 시작"), 1800);
        mainHandler.postDelayed(() -> handleRoutineIntent(getIntent()), 2200);
    }

    private void bindViews() {
        tvTransportStatus = findViewById(R.id.tvTransportStatus);
        tvActionLog = findViewById(R.id.tvActionLog);
        tvResidentStatus = findViewById(R.id.tvResidentStatus);
        ivPreview = findViewById(R.id.ivPreview);

        tabHome = findViewById(R.id.tabHome);
        tabGeminiWeb = findViewById(R.id.tabGeminiWeb);
        tabMemory = findViewById(R.id.tabMemory);
        tabBle = findViewById(R.id.tabBle);
        tabRoutine = findViewById(R.id.tabRoutine);

        navHome = findViewById(R.id.navHome);
        navWeb = findViewById(R.id.navWeb);
        navMemory = findViewById(R.id.navMemory);
        navBle = findViewById(R.id.navBle);
        navRoutine = findViewById(R.id.navRoutine);

        webGemini = findViewById(R.id.webGemini);
        etMemoryInput = findViewById(R.id.etMemoryInput);
        etMemorySearch = findViewById(R.id.etMemorySearch);
        tvGattUuids = findViewById(R.id.tvGattUuids);
        btnCheckUpdate = findViewById(R.id.btnCheckUpdate);
    }

    private void setupNavigation() {
        navHome.setOnClickListener(v -> switchTab(TAB_HOME));
        navWeb.setOnClickListener(v -> switchTab(TAB_GEMINI));
        navMemory.setOnClickListener(v -> {
            switchTab(TAB_MEMORY);
            refreshMemoryList(etMemorySearch.getText().toString());
        });
        navBle.setOnClickListener(v -> switchTab(TAB_BLE));
        navRoutine.setOnClickListener(v -> {
            switchTab(TAB_ROUTINE);
            refreshRoutineList();
        });
    }

    /**
     * v1.3: tabGeminiWeb(상주 Gemini WebView)는 어떤 탭에서도 GONE으로 만들지 않는다.
     * 홈/기억/BLE/루틴은 WebView 위에 덮이는 오버레이일 뿐이라 WebView는 계속 살아서 로딩·응답한다.
     */
    private void switchTab(int index) {
        tabGeminiWeb.setVisibility(View.VISIBLE);
        tabHome.setVisibility(index == TAB_HOME ? View.VISIBLE : View.GONE);
        tabMemory.setVisibility(index == TAB_MEMORY ? View.VISIBLE : View.GONE);
        tabBle.setVisibility(index == TAB_BLE ? View.VISIBLE : View.GONE);
        tabRoutine.setVisibility(index == TAB_ROUTINE ? View.VISIBLE : View.GONE);

        Button[] buttons = {navHome, navWeb, navMemory, navBle, navRoutine};
        for (int i = 0; i < buttons.length; i++) {
            buttons[i].setBackgroundResource(i == index
                    ? R.drawable.bg_glass_capsule_accent : android.R.color.transparent);
            buttons[i].setTextColor(i == index ? 0xFFFFFFFF : 0xCCFFFFFF);
        }
    }

    private void logAction(String message) {
        if (tvActionLog != null) tvActionLog.setText(message);
        if (tvResidentStatus != null) tvResidentStatus.setText(message);
    }

    // ------------------------------------------------------------------ 음성 파이프라인

    private void setupVoiceHelper() {
        voiceHelper = new VoiceCommandHelper(this, new VoiceCommandHelper.VoiceListener() {
            @Override
            public void onListeningState(boolean listening, String message) {
                logAction(message);
            }

            @Override
            public void onCommandParsed(VoiceCommandHelper.CommandType type, String rawText, String payload) {
                dispatchCommand(type, rawText, payload);
            }

            @Override
            public void onError(String errorMessage) {
                audioRouter.stopBluetoothVoiceRoute();
                logAction(errorMessage);
                if (errorMessage != null && errorMessage.contains("권한")) {
                    setVoiceStandby(false);
                    return;
                }
                if (voiceStandbyEnabled) {
                    maybeResumeStandby(900);
                }
            }
        });
    }

    /**
     * v1.3: BLE/블루투스 오디오 스트림 등 외부에서 인식된 음성 텍스트를 음성 명령과 동일한
     * 파이프라인(기억/번역/설명/인식/자유발화→상주 Gemini)으로 넘기는 진입점.
     */
    public void onExternalAudioRecognized(String text) {
        if (text == null || text.trim().isEmpty()) return;
        String trimmed = text.trim();
        VoiceCommandHelper.CommandType type = VoiceCommandHelper.classify(trimmed);
        String payload = VoiceCommandHelper.payloadFor(type, trimmed);
        dispatchCommand(type, trimmed, payload);
    }

    private void dispatchCommand(VoiceCommandHelper.CommandType type, String rawText, String payload) {
        audioRouter.stopBluetoothVoiceRoute();
        String safeRaw = rawText == null ? "" : rawText.trim();
        logAction("음성 인식: \"" + safeRaw + "\" → " + type);

        switch (type) {
            case REMEMBER: {
                String memo = (payload == null || payload.isEmpty()) ? safeRaw : payload;
                memoryStore.add(memo, latestPhotoUri != null ? latestPhotoUri.toString() : "");
                refreshMemoryList(etMemorySearch.getText().toString());
                speak("기억했습니다. " + memo);
                break;
            }
            case DESCRIBE:
                runPromptWithPhoto(GeminiBridge.PROMPT_DESCRIBE);
                break;
            case TRANSLATE: {
                boolean hasPhoto = latestPhotoUri != null;
                String prompt = VoiceCommandRouter.translatePrompt(safeRaw, hasPhoto);
                sendPromptToInAppGemini(hasPhoto ? latestPhotoUri : null, prompt);
                break;
            }
            case RECOGNIZE:
                runPromptWithPhoto(GeminiBridge.PROMPT_RECOGNIZE);
                break;
            case ROUTINE: {
                // v1.4: "루틴 ..." / "... 실행" → 제목이 일치하는 활성 루틴을 즉시 실행
                RoutineLogic.RoutineItem match = RoutineLogic.findByVoiceCommand(routineStore.loadAll(), safeRaw);
                if (match != null) {
                    executeRoutine(match, "음성 명령");
                    Toast.makeText(this, "루틴 실행: " + match.title, Toast.LENGTH_SHORT).show();
                } else {
                    logAction("일치하는 루틴이 없어 상주 Gemini로 전달합니다: " + shorten(safeRaw, 40));
                    sendPromptToInAppGemini(null, VoiceCommandRouter.generalPrompt(safeRaw));
                }
                break;
            }
            case GENERAL_GEMINI:
            default: {
                // 인식된 자유 발화 전체를 버리지 않고 상주 Gemini로 그대로 자동 전송한다.
                String prompt = VoiceCommandRouter.generalPrompt(safeRaw);
                if (prompt.isEmpty()) {
                    logAction("인식된 발화가 비어 있습니다.");
                } else {
                    sendPromptToInAppGemini(null, prompt);
                }
                break;
            }
        }

        // 앱이 TTS를 직접 울리지 않은 경우(자유 발화 전송, 사진 전송 등)에도 상시 대기라면 다시 듣는다.
        if (voiceStandbyEnabled && !ttsBusy) {
            maybeResumeStandby(900);
        }
    }

    private void runPromptWithPhoto(String prompt) {
        if (latestPhotoUri != null) {
            sendPromptToInAppGemini(latestPhotoUri, prompt);
        } else {
            pendingVoicePrompt = prompt;
            speak("먼저 사진을 촬영합니다.");
            capturePhoto();
        }
    }

    /** 모든 Gemini 요청은 상주 중인 앱 내 Gemini WebView로만 전달한다. 외부 앱/브라우저를 띄우지 않는다. */
    private void sendPromptToInAppGemini(Uri imageUri, String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) return;
        lastSentPrompt = prompt.trim();
        lastSpokenResponse = "";
        switchTab(TAB_GEMINI);
        GeminiBridge.sendToInAppGemini(this, webGemini, imageUri, prompt);
        if (imageUri != null) {
            logAction("상주 Gemini로 사진+프롬프트 전달: " + shorten(prompt, 42));
        } else {
            logAction("상주 Gemini로 프롬프트 전달: " + shorten(prompt, 42));
        }
    }

    // ------------------------------------------------------------------ 상주 바 (퀵 독 · 토글)

    private void setupResidentBar() {
        btnVoiceStandby = findViewById(R.id.btnVoiceStandby);
        btnPhotoAutoMode = findViewById(R.id.btnPhotoAutoMode);
        btnTtsRead = findViewById(R.id.btnTtsRead);

        btnDockPhoto = findViewById(R.id.btnDockPhoto);
        btnDockVoice = findViewById(R.id.btnDockVoice);
        btnDockTranslate = findViewById(R.id.btnDockTranslate);
        btnDockDescribe = findViewById(R.id.btnDockDescribe);
        btnDockRecognize = findViewById(R.id.btnDockRecognize);
        btnDockMemory = findViewById(R.id.btnDockMemory);
        btnDockBle = findViewById(R.id.btnDockBle);
        btnDockRoutine = findViewById(R.id.btnDockRoutine);

        btnDockPhoto.setOnClickListener(v -> capturePhoto());
        btnDockVoice.setOnClickListener(v -> toggleVoiceListening());
        btnDockTranslate.setOnClickListener(v -> runPromptWithPhoto(GeminiBridge.PROMPT_TRANSLATE));
        btnDockDescribe.setOnClickListener(v -> runPromptWithPhoto(GeminiBridge.PROMPT_DESCRIBE));
        btnDockRecognize.setOnClickListener(v -> runPromptWithPhoto(GeminiBridge.PROMPT_RECOGNIZE));
        btnDockMemory.setOnClickListener(v -> {
            switchTab(TAB_MEMORY);
            refreshMemoryList(etMemorySearch.getText().toString());
        });
        btnDockBle.setOnClickListener(v -> switchTab(TAB_BLE));
        btnDockRoutine.setOnClickListener(v -> {
            switchTab(TAB_ROUTINE);
            refreshRoutineList();
        });

        btnVoiceStandby.setOnClickListener(v -> setVoiceStandby(!voiceStandbyEnabled));
        btnPhotoAutoMode.setOnClickListener(v -> {
            photoAutoMode = PhotoAutoPolicy.next(photoAutoMode);
            prefs.edit().putString(KEY_PHOTO_AUTO_MODE, photoAutoMode.name()).apply();
            updateResidentUi();
            logAction("사진 자동 전송 모드: " + PhotoAutoPolicy.label(photoAutoMode));
        });
        btnTtsRead.setOnClickListener(v -> {
            ttsReadEnabled = !ttsReadEnabled;
            prefs.edit().putBoolean(KEY_TTS_READ, ttsReadEnabled).apply();
            updateResidentUi();
            logAction("Gemini 응답 TTS 읽기: " + (ttsReadEnabled ? "ON" : "OFF"));
        });
    }

    private void updateResidentUi() {
        setToggleStyle(btnVoiceStandby, voiceStandbyEnabled,
                "음성 대기 " + (voiceStandbyEnabled ? "ON" : "OFF"));
        setToggleStyle(btnPhotoAutoMode, photoAutoMode != PhotoAutoPolicy.Mode.OFF,
                "사진 자동: " + PhotoAutoPolicy.label(photoAutoMode));
        setToggleStyle(btnTtsRead, ttsReadEnabled,
                "응답 읽기 " + (ttsReadEnabled ? "ON" : "OFF"));
    }

    private void setToggleStyle(Button button, boolean active, String label) {
        if (button == null) return;
        button.setText(label);
        button.setBackgroundResource(active
                ? R.drawable.bg_glass_capsule_accent : R.drawable.bg_glass_capsule);
        button.setTextColor(active ? 0xFFFFFFFF : 0xCCFFFFFF);
    }

    private void toggleVoiceListening() {
        if (voiceHelper.isListening()) {
            voiceHelper.stopListening();
        } else {
            audioRouter.startBluetoothVoiceRoute();
            voiceHelper.startListening();
        }
    }

    private void setVoiceStandby(boolean enabled) {
        voiceStandbyEnabled = enabled;
        prefs.edit().putBoolean(KEY_VOICE_STANDBY, enabled).apply();
        if (enabled) {
            if (!voiceHelper.isListening()) {
                audioRouter.startBluetoothVoiceRoute();
                voiceHelper.startListening();
            }
        } else {
            cancelStandbyResume();
            if (voiceHelper.isListening()) voiceHelper.stopListening();
        }
        updateResidentUi();
        logAction("상시 음성 대기: " + (enabled ? "ON (말이 끝나면 자동으로 다시 듣습니다)" : "OFF"));
    }

    private void maybeResumeStandby(long delayMs) {
        if (!voiceStandbyEnabled) return;
        cancelStandbyResume();
        standbyRestartRunnable = () -> {
            if (!voiceStandbyEnabled || !resumed) return;
            if (tts != null && tts.isSpeaking()) {
                mainHandler.postDelayed(standbyRestartRunnable, 500);
                return;
            }
            if (voiceHelper == null || voiceHelper.isListening()) return;
            if (pendingVoicePrompt != null) return; // 카메라 촬영 대기 중
            audioRouter.startBluetoothVoiceRoute();
            voiceHelper.startListening();
        };
        mainHandler.postDelayed(standbyRestartRunnable, Math.max(0, delayMs));
    }

    private void cancelStandbyResume() {
        if (standbyRestartRunnable != null) {
            mainHandler.removeCallbacks(standbyRestartRunnable);
        }
    }

    // ------------------------------------------------------------------ Gemini 응답 TTS 읽기

    private void onGeminiResponse(String text) {
        if (text == null) return;
        String cleaned = ResponseTextPolicy.cleanForSpeech(text);
        if (cleaned.isEmpty()) return;
        if (!ttsReadEnabled) {
            logAction("Gemini 응답 도착 (" + cleaned.length() + "자 · 응답 읽기 OFF)");
            return;
        }
        if (ResponseTextPolicy.isSameResponse(cleaned, lastSpokenResponse)) return;
        if (ResponseTextPolicy.isUserEcho(cleaned, lastSentPrompt)) return;
        lastSpokenResponse = cleaned;
        logAction("Gemini 응답 수신 (" + cleaned.length() + "자) → TTS로 읽습니다");
        speak(cleaned);
    }

    private void setupHomeActions() {
        findViewById(R.id.btnPhoto).setOnClickListener(v -> capturePhoto());
        findViewById(R.id.btnVideo).setOnClickListener(v -> recordVideo());
        findViewById(R.id.btnAudio).setOnClickListener(v -> toggleAudioRecording());

        View btnQuick = findViewById(R.id.btnQuickRemember);
        btnQuick.setOnClickListener(v -> toggleVoiceListening());
        btnQuick.setOnLongClickListener(v -> {
            String path = latestPhotoUri != null ? latestPhotoUri.toString() : "";
            String memo = latestPhotoUri != null ? "방금 촬영한 장면 기억" : "빠른 기억";
            memoryStore.add(memo, path);
            speak("현재 장면을 기억 저장소에 추가했습니다.");
            logAction("기억 저장 완료: " + memo);
            return true;
        });

        // 최신 사진이 있으면 사진+프롬프트, 없으면 먼저 촬영한 뒤 상주 Gemini로 보낸다.
        findViewById(R.id.btnDescribe).setOnClickListener(v -> runPromptWithPhoto(GeminiBridge.PROMPT_DESCRIBE));
        findViewById(R.id.btnTranslate).setOnClickListener(v -> runPromptWithPhoto(GeminiBridge.PROMPT_TRANSLATE));
        findViewById(R.id.btnRecognize).setOnClickListener(v -> runPromptWithPhoto(GeminiBridge.PROMPT_RECOGNIZE));

        findViewById(R.id.btnReloadWeb).setOnClickListener(v -> webGemini.reload());
    }

    private void setupMemoryTab() {
        ListView lvMemories = findViewById(R.id.lvMemories);
        memoryAdapter = new ArrayAdapter<>(this, R.layout.item_glass_list, android.R.id.text1, currentMemories);
        lvMemories.setAdapter(memoryAdapter);

        findViewById(R.id.btnSaveMemory).setOnClickListener(v -> {
            String text = etMemoryInput.getText().toString().trim();
            if (text.isEmpty()) {
                Toast.makeText(this, "내용을 입력하세요.", Toast.LENGTH_SHORT).show();
                return;
            }
            memoryStore.add(text, latestPhotoUri != null ? latestPhotoUri.toString() : "");
            etMemoryInput.setText("");
            refreshMemoryList(etMemorySearch.getText().toString());
            speak("저장했습니다.");
        });

        etMemorySearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                refreshMemoryList(s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        lvMemories.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < currentMemories.size()) {
                speak(currentMemories.get(position).text);
            }
        });

        lvMemories.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < currentMemories.size()) {
                memoryStore.deleteById(currentMemories.get(position).id);
                refreshMemoryList(etMemorySearch.getText().toString());
                Toast.makeText(this, "기억을 삭제했습니다.", Toast.LENGTH_SHORT).show();
            }
            return true;
        });

        refreshMemoryList("");
    }

    private void refreshMemoryList(String query) {
        if (memoryAdapter == null) return;
        currentMemories.clear();
        currentMemories.addAll(memoryStore.search(query));
        memoryAdapter.notifyDataSetChanged();
    }

    private void setupBleTab() {
        ListView lvBleDevices = findViewById(R.id.lvBleDevices);
        bleAdapter = new ArrayAdapter<>(this, R.layout.item_glass_list, android.R.id.text1, bleLabels);
        lvBleDevices.setAdapter(bleAdapter);

        bleTransport.setUiListener(new BleGlassesTransport.BleUiListener() {
            @Override
            public void onDeviceDiscovered(BluetoothDevice device, String displayLabel) {
                bleDevices.add(device);
                bleLabels.add(displayLabel);
                bleAdapter.notifyDataSetChanged();
            }

            @Override
            public void onConnectionState(String statusText) {
                tvTransportStatus.setText("BLE: " + statusText);
                // v1.4: 글래스(BLE) 연결 성공 시 ON_BLE_CONNECT 루틴 자동 실행
                if (statusText != null && statusText.startsWith("연결됨")) {
                    mainHandler.postDelayed(() -> runEventRoutines(RoutineLogic.Trigger.ON_BLE_CONNECT, "글래스 연결"), 300);
                }
            }

            @Override
            public void onGattDumpReady(String uuidReport) {
                tvGattUuids.setText(uuidReport);
            }

            @Override
            public void onNotificationReceived(String uuid, String hexData) {
                logAction("BLE 수신 [" + uuid + "]: " + hexData);
            }

            @Override
            public void onPhotoReceived(Uri photoUri) {
                // v1.3: 글래스에서 넘어온 사진도 폰 카메라 촬영과 같은 자동 처리 파이프라인으로 보낸다.
                MainActivity.this.onPhotoReceived(photoUri);
            }
        });

        findViewById(R.id.btnBleScan).setOnClickListener(v -> {
            bleDevices.clear();
            bleLabels.clear();
            bleAdapter.notifyDataSetChanged();
            activeTransport = bleTransport;
            bleTransport.startScan();
        });

        lvBleDevices.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < bleDevices.size()) {
                bleTransport.connectAndInspectGatt(bleDevices.get(position));
            }
        });

        findViewById(R.id.btnCopyUuid).setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("GATT UUIDs", tvGattUuids.getText()));
                Toast.makeText(this, "GATT UUID 리포트를 복사했습니다.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    // ------------------------------------------------------------------ 루틴 (v1.4)

    private void setupRoutineTab() {
        routineStore = new RoutineStore(this);
        etRoutineTitle = findViewById(R.id.etRoutineTitle);
        etRoutinePayload = findViewById(R.id.etRoutinePayload);
        spRoutineTrigger = findViewById(R.id.spRoutineTrigger);
        spRoutineAction = findViewById(R.id.spRoutineAction);
        btnRoutineTime = findViewById(R.id.btnRoutineTime);
        btnAddRoutine = findViewById(R.id.btnAddRoutine);
        ListView lvRoutines = findViewById(R.id.lvRoutines);

        RoutineLogic.Trigger[] triggers = RoutineLogic.Trigger.values();
        String[] triggerLabels = new String[triggers.length];
        for (int i = 0; i < triggers.length; i++) triggerLabels[i] = triggers[i].label();
        ArrayAdapter<String> triggerAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, triggerLabels);
        triggerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spRoutineTrigger.setAdapter(triggerAdapter);
        spRoutineTrigger.setSelection(0);

        RoutineLogic.Action[] actions = RoutineLogic.Action.values();
        String[] actionLabels = new String[actions.length];
        for (int i = 0; i < actions.length; i++) actionLabels[i] = actions[i].label();
        ArrayAdapter<String> actionAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, actionLabels);
        actionAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spRoutineAction.setAdapter(actionAdapter);
        spRoutineAction.setSelection(0);

        updateRoutineTimeButton();
        updatePayloadHint(selectedAction());

        btnRoutineTime.setOnClickListener(v -> new TimePickerDialog(this,
                (view, hourOfDay, minute) -> {
                    routineHour = hourOfDay;
                    routineMinute = minute;
                    updateRoutineTimeButton();
                }, routineHour, routineMinute, true).show());

        spRoutineTrigger.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                updateRoutineTimeButton();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {
                updateRoutineTimeButton();
            }
        });

        spRoutineAction.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                updatePayloadHint(selectedAction());
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        btnAddRoutine.setOnClickListener(v -> addRoutineFromForm());

        routineAdapter = new ArrayAdapter<>(this, R.layout.item_glass_list, android.R.id.text1, currentRoutines);
        lvRoutines.setAdapter(routineAdapter);

        lvRoutines.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < currentRoutines.size()) {
                // 항목 탭: 즉시 실행
                executeRoutine(currentRoutines.get(position), "목록 탭");
            }
        });

        lvRoutines.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= currentRoutines.size()) return true;
            RoutineLogic.RoutineItem item = currentRoutines.get(position);
            String toggleLabel = item.enabled ? "끄기" : "켜기";
            new AlertDialog.Builder(this)
                    .setTitle(item.title)
                    .setItems(new String[]{toggleLabel, "삭제"}, (dialog, which) -> {
                        if (which == 0) {
                            boolean nowEnabled = routineStore.toggle(item.id);
                            refreshRoutineList();
                            RoutineScheduler.rescheduleAll(MainActivity.this, routineStore.loadAll());
                            Toast.makeText(MainActivity.this,
                                    item.title + " " + (nowEnabled ? "켜짐" : "꺼짐"), Toast.LENGTH_SHORT).show();
                        } else {
                            routineStore.deleteById(item.id);
                            refreshRoutineList();
                            RoutineScheduler.rescheduleAll(MainActivity.this, routineStore.loadAll());
                            Toast.makeText(MainActivity.this, "루틴 삭제: " + item.title, Toast.LENGTH_SHORT).show();
                        }
                    })
                    .show();
            return true;
        });

        refreshRoutineList();
        RoutineScheduler.rescheduleAll(this, routineStore.loadAll());
    }

    private RoutineLogic.Trigger selectedTrigger() {
        int pos = spRoutineTrigger == null ? 0 : spRoutineTrigger.getSelectedItemPosition();
        RoutineLogic.Trigger[] values = RoutineLogic.Trigger.values();
        return (pos >= 0 && pos < values.length) ? values[pos] : RoutineLogic.Trigger.TIME;
    }

    private RoutineLogic.Action selectedAction() {
        int pos = spRoutineAction == null ? 0 : spRoutineAction.getSelectedItemPosition();
        RoutineLogic.Action[] values = RoutineLogic.Action.values();
        return (pos >= 0 && pos < values.length) ? values[pos] : RoutineLogic.Action.GEMINI_PROMPT;
    }

    private void updateRoutineTimeButton() {
        if (btnRoutineTime == null) return;
        if (selectedTrigger() == RoutineLogic.Trigger.TIME) {
            btnRoutineTime.setText("매일 " + RoutineLogic.formatTime(routineHour, routineMinute));
            btnRoutineTime.setEnabled(true);
            btnRoutineTime.setAlpha(1f);
        } else {
            btnRoutineTime.setText("시각 없음");
            btnRoutineTime.setEnabled(false);
            btnRoutineTime.setAlpha(0.5f);
        }
    }

    private void updatePayloadHint(RoutineLogic.Action action) {
        if (etRoutinePayload == null) return;
        switch (action) {
            case GEMINI_PROMPT:
                etRoutinePayload.setHint("Gemini에 보낼 질문 (예: 오늘 날씨랑 중요한 일 짧게 브리핑해 줘)");
                break;
            case MEMORY_SUMMARY:
                etRoutinePayload.setHint("비워 두면 오늘 기억을 요약해 읽어줍니다");
                break;
            case MODE_PRESET:
                etRoutinePayload.setHint("모드값 (기본: " + RoutineLogic.DEFAULT_MODE_PRESET + ")");
                break;
            case TTS_SAY:
            default:
                etRoutinePayload.setHint("TTS로 읽을 안내 문구");
                break;
        }
    }

    private void addRoutineFromForm() {
        String title = etRoutineTitle.getText().toString().trim();
        if (title.isEmpty()) {
            Toast.makeText(this, "루틴 이름을 입력하세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        RoutineLogic.Trigger trigger = selectedTrigger();
        RoutineLogic.Action action = selectedAction();
        String payload = etRoutinePayload.getText().toString().trim();
        if (payload.isEmpty()) payload = RoutineLogic.defaultActionPayload(action);
        if (payload.isEmpty() && action == RoutineLogic.Action.GEMINI_PROMPT) {
            Toast.makeText(this, "Gemini에 보낼 질문을 입력하세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (payload.isEmpty() && action == RoutineLogic.Action.TTS_SAY) {
            Toast.makeText(this, "TTS로 읽을 문구를 입력하세요.", Toast.LENGTH_SHORT).show();
            return;
        }

        RoutineLogic.RoutineItem item = new RoutineLogic.RoutineItem();
        item.title = title;
        item.triggerType = trigger.name();
        item.hour = routineHour;
        item.minute = routineMinute;
        item.actionType = action.name();
        item.actionPayload = payload;
        item.enabled = true;
        item.lastRunDate = "";
        if (trigger == RoutineLogic.Trigger.TIME) {
            // 이미 지난 시각으로 등록한 루틴은 예약 시각에 바로 울리지 않고 내일부터 실행한다.
            Calendar now = Calendar.getInstance();
            String today = RoutineLogic.todayKey(now.getTimeInMillis());
            int nowMinutes = RoutineLogic.minutesOfDay(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE));
            if (RoutineLogic.minutesOfDay(routineHour, routineMinute) <= nowMinutes) {
                item.lastRunDate = today;
            }
        }

        RoutineLogic.RoutineItem added = routineStore.add(item);
        refreshRoutineList();
        RoutineScheduler.rescheduleAll(this, routineStore.loadAll());
        etRoutineTitle.setText("");
        etRoutinePayload.setText("");
        Toast.makeText(this, "루틴 추가: " + added.title, Toast.LENGTH_SHORT).show();
        logAction("루틴 추가: " + added.title + " (" + trigger.label() + " · " + action.label() + ")");
    }

    private void refreshRoutineList() {
        if (routineStore == null || routineAdapter == null) return;
        currentRoutines.clear();
        currentRoutines.addAll(routineStore.loadAll());
        routineAdapter.notifyDataSetChanged();
    }

    /** 루틴 1개를 지금 실행한다(탭·음성 명령·이벤트 트리거·예약 시각 공용). */
    private void executeRoutine(RoutineLogic.RoutineItem item, String source) {
        if (item == null) return;
        logAction("루틴 실행: " + item.title + " (" + source + ")");
        RoutineLogic.Action action = item.action();
        String payload = item.actionPayload == null ? "" : item.actionPayload.trim();

        switch (action) {
            case GEMINI_PROMPT: {
                String prompt = payload.isEmpty() ? item.title : payload;
                sendPromptToInAppGemini(null, prompt);
                break;
            }
            case MEMORY_SUMMARY: {
                List<MemoryStore.MemoryItem> all = memoryStore.search("");
                String today = RoutineLogic.todayKey(System.currentTimeMillis());
                List<String> todayTexts = new ArrayList<>();
                List<String> recentTexts = new ArrayList<>();
                for (MemoryStore.MemoryItem m : all) {
                    if (recentTexts.size() < 3) recentTexts.add(m.text);
                    if (RoutineLogic.todayKey(m.createdAt).equals(today)) todayTexts.add(m.text);
                }
                String summary = RoutineLogic.buildMemorySummary(todayTexts, recentTexts);
                logAction("루틴 기억 요약: " + shorten(summary, 60));
                speak(summary);
                break;
            }
            case MODE_PRESET: {
                String preset = payload.isEmpty() ? RoutineLogic.DEFAULT_MODE_PRESET : payload;
                String applied = applyModePreset(preset);
                logAction("루틴 모드 적용: " + applied);
                speak("루틴 모드를 적용했습니다. " + applied);
                break;
            }
            case TTS_SAY:
            default: {
                String text = payload.isEmpty() ? item.title : payload;
                logAction("루틴 TTS 안내: " + shorten(text, 60));
                speak(text);
                break;
            }
        }

        routineStore.markExecutedToday(item.id, RoutineLogic.todayKey(System.currentTimeMillis()));
        refreshRoutineList();
    }

    /** "VOICE_ON|PHOTO_TRANSLATE" 같은 모드값을 상주 바 토글에 반영한다. */
    private String applyModePreset(String payload) {
        for (String token : RoutineLogic.parsePresetTokens(payload)) {
            switch (token) {
                case "VOICE_ON":
                    if (!voiceStandbyEnabled) setVoiceStandby(true);
                    break;
                case "VOICE_OFF":
                    if (voiceStandbyEnabled) setVoiceStandby(false);
                    break;
                case "PHOTO_TRANSLATE":
                    photoAutoMode = PhotoAutoPolicy.Mode.AUTO_TRANSLATE;
                    prefs.edit().putString(KEY_PHOTO_AUTO_MODE, photoAutoMode.name()).apply();
                    break;
                case "PHOTO_DESCRIBE":
                    photoAutoMode = PhotoAutoPolicy.Mode.AUTO_DESCRIBE;
                    prefs.edit().putString(KEY_PHOTO_AUTO_MODE, photoAutoMode.name()).apply();
                    break;
                case "PHOTO_OFF":
                    photoAutoMode = PhotoAutoPolicy.Mode.OFF;
                    prefs.edit().putString(KEY_PHOTO_AUTO_MODE, photoAutoMode.name()).apply();
                    break;
                case "TTS_ON":
                    ttsReadEnabled = true;
                    prefs.edit().putBoolean(KEY_TTS_READ, true).apply();
                    break;
                case "TTS_OFF":
                    ttsReadEnabled = false;
                    prefs.edit().putBoolean(KEY_TTS_READ, false).apply();
                    break;
                default:
                    break;
            }
        }
        updateResidentUi();
        return RoutineLogic.presetDescription(payload);
    }

    /** 이벤트 트리거(ON_APP_START / ON_BLE_CONNECT)에 해당하는 활성 루틴을 모두 실행한다. */
    private void runEventRoutines(RoutineLogic.Trigger trigger, String source) {
        if (routineStore == null) return;
        for (RoutineLogic.RoutineItem item : RoutineLogic.triggeredBy(routineStore.loadAll(), trigger)) {
            executeRoutine(item, source);
        }
    }

    /** 앱 포그라운드 1분 주기 체크 + 앱 실행 직후 미실행 TIME 루틴 체크. */
    private void startRoutineTicker() {
        stopRoutineTicker();
        routineTickRunnable = new Runnable() {
            @Override
            public void run() {
                checkDueTimeRoutines();
                if (resumed) {
                    mainHandler.postDelayed(this, ROUTINE_CHECK_INTERVAL_MS);
                }
            }
        };
        mainHandler.postDelayed(routineTickRunnable, 1600);
    }

    private void stopRoutineTicker() {
        if (routineTickRunnable != null) {
            mainHandler.removeCallbacks(routineTickRunnable);
            routineTickRunnable = null;
        }
    }

    private void checkDueTimeRoutines() {
        if (routineStore == null) return;
        Calendar now = Calendar.getInstance();
        String today = RoutineLogic.todayKey(now.getTimeInMillis());
        List<RoutineLogic.RoutineItem> due = RoutineLogic.dueTimeRoutines(
                routineStore.loadAll(), now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), today);
        for (RoutineLogic.RoutineItem item : due) {
            executeRoutine(item, "예약 시각");
        }
    }

    /** RoutineReceiver가 앱이 화면에 떠 있을 때 예약 루틴을 바로 실행하도록 부른다. */
    static boolean notifyRoutineDue(final RoutineLogic.RoutineItem item) {
        final MainActivity activity = activeInstance;
        if (activity == null || item == null) return false;
        activity.mainHandler.post(() -> activity.executeRoutine(item, "예약 시각"));
        return true;
    }

    /** 알림을 눌러 들어온 경우 해당 루틴을 실행한다. */
    private void handleRoutineIntent(Intent intent) {
        if (intent == null || routineStore == null) return;
        String routineId = intent.getStringExtra(RoutineReceiver.EXTRA_ROUTINE_ID);
        if (routineId == null) return;
        intent.removeExtra(RoutineReceiver.EXTRA_ROUTINE_ID);
        RoutineLogic.RoutineItem item = routineStore.findById(routineId);
        if (item == null || !item.enabled) return;
        if (item.trigger() == RoutineLogic.Trigger.TIME
                && RoutineLogic.todayKey(System.currentTimeMillis()).equals(item.lastRunDate)) {
            return; // 1분 주기 체크가 이미 오늘 실행함
        }
        executeRoutine(item, "알림");
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        setIntent(intent);
        mainHandler.post(() -> handleRoutineIntent(intent));
    }

    // ------------------------------------------------------------------ 사진 자동 수신 · 자동 처리

    /** v1.3: 글래스(BLE)에서 사진이 들어왔을 때 BleGlassesTransport.onPhotoReceived가 부르는 진입점. */
    public void onPhotoReceived(Uri photoUri) {
        if (photoUri == null) return;
        latestPhotoUri = photoUri;
        try {
            ivPreview.setImageURI(photoUri);
        } catch (Exception ignored) {
        }
        speak("글래스 사진을 받았습니다.");
        if (PhotoAutoPolicy.shouldAutoSend(photoAutoMode)) {
            autoSendPhoto(photoUri);
        } else {
            logAction("글래스 사진 수신 완료. 퀵 독에서 번역/앞 설명을 누르세요.");
        }
    }

    /** 새 사진을 선택된 자동 모드(자동 설명 / 자동 번역) 프롬프트로 상주 Gemini에 즉시 전송한다. */
    private void autoSendPhoto(Uri photoUri) {
        if (photoUri == null || !PhotoAutoPolicy.shouldAutoSend(photoAutoMode)) return;
        String prompt = photoAutoMode == PhotoAutoPolicy.Mode.AUTO_TRANSLATE
                ? GeminiBridge.PROMPT_TRANSLATE : GeminiBridge.PROMPT_DESCRIBE;
        logAction("사진 자동 전송(" + PhotoAutoPolicy.label(photoAutoMode) + ") → 상주 Gemini");
        sendPromptToInAppGemini(photoUri, prompt);
    }

    private String shorten(String text, int max) {
        if (text == null) return "";
        String oneLine = text.replace('\n', ' ');
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "…";
    }

    // ------------------------------------------------------------------ 앱 내 업데이트

    private void setupUpdateUi() {
        String currentName = AppUpdater.currentVersionName(this);
        btnCheckUpdate.setText("v" + currentName + " · 업데이트");
        btnCheckUpdate.setOnClickListener(v -> checkForUpdates(false));
    }

    private void restoreUpdateButton() {
        String currentName = AppUpdater.currentVersionName(this);
        btnCheckUpdate.setEnabled(true);
        btnCheckUpdate.setText("v" + currentName + " · 업데이트");
    }

    private void checkForUpdates(boolean silent) {
        if (updateCheckRunning || updateDownloadRunning) return;
        updateCheckRunning = true;
        btnCheckUpdate.setEnabled(false);
        btnCheckUpdate.setText("확인 중…");
        if (!silent) {
            logAction("최신 버전 확인 중…");
        }
        AppUpdater.checkLatestAsync(this, (latest, currentCode, currentName, error) -> {
            updateCheckRunning = false;
            restoreUpdateButton();
            if (error != null) {
                if (!silent) {
                    logAction("업데이트 확인 실패: " + error);
                    Toast.makeText(this, "업데이트 확인 실패: " + error, Toast.LENGTH_SHORT).show();
                }
                return;
            }
            if (latest == null || latest.versionCode <= currentCode) {
                if (!silent) {
                    logAction("최신 버전입니다 (v" + currentName + ")");
                    Toast.makeText(this, "최신 버전입니다 (v" + currentName + ")", Toast.LENGTH_SHORT).show();
                }
                return;
            }

            logAction("새 버전 v" + latest.versionName + " 발견! 업데이트 버튼을 누르거나 아래에서 진행하세요.");
            String message = (latest.notes.isEmpty() ? "새 버전이 있습니다." : latest.notes)
                    + "\n\n현재: v" + currentName + " (" + currentCode + ")"
                    + "\n새 버전: v" + latest.versionName + " (" + latest.versionCode + ")"
                    + "\n\n지금 다운로드해서 업데이트할까요?";
            new AlertDialog.Builder(this)
                    .setTitle("업데이트 가능: v" + latest.versionName)
                    .setMessage(message)
                    .setPositiveButton("업데이트", (dialog, which) -> startUpdateDownload(latest))
                    .setNegativeButton("나중에", null)
                    .show();
        });
    }

    private void startUpdateDownload(AppUpdater.VersionInfo info) {
        if (updateDownloadRunning) return;
        updateDownloadRunning = true;
        btnCheckUpdate.setEnabled(false);
        btnCheckUpdate.setText("다운로드 0%");
        logAction("v" + info.versionName + " 업데이트 다운로드 중…");
        AppUpdater.downloadApkAsync(this, info.apkUrl, new AppUpdater.DownloadCallback() {
            @Override
            public void onProgress(int percent) {
                if (percent >= 0) {
                    btnCheckUpdate.setText("다운로드 " + percent + "%");
                }
            }

            @Override
            public void onDone(File apkFile) {
                updateDownloadRunning = false;
                restoreUpdateButton();
                logAction("업데이트 다운로드 완료. 설치 화면을 엽니다.");
                proceedToInstall(apkFile);
            }

            @Override
            public void onError(String message) {
                updateDownloadRunning = false;
                restoreUpdateButton();
                logAction("업데이트 다운로드 실패: " + message);
                Toast.makeText(MainActivity.this, "업데이트 다운로드 실패: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void proceedToInstall(File apkFile) {
        if (apkFile == null || !apkFile.exists()) {
            logAction("업데이트 파일을 찾을 수 없습니다.");
            return;
        }
        if (!AppUpdater.canRequestPackageInstalls(this)) {
            pendingInstallApk = apkFile;
            logAction("설정에서 '알 수 없는 앱 설치'를 허용하면 바로 설치 화면이 열립니다.");
            Toast.makeText(this, "이 앱의 '알 수 없는 앱 설치'를 허용해 주세요.", Toast.LENGTH_LONG).show();
            AppUpdater.openUnknownAppSourcesSettings(this);
            return;
        }
        pendingInstallApk = null;
        try {
            AppUpdater.installApk(this, apkFile);
        } catch (Exception e) {
            logAction("설치 화면을 열 수 없습니다: " + e.getMessage());
            Toast.makeText(this, "설치 화면을 열 수 없습니다: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        activeInstance = this;
        startRoutineTicker();
        // 상주 Gemini: WebView 타이머를 명시적으로 이어서 실행한다(어디서도 pauseTimers 호출 안 함).
        if (webGemini != null) {
            webGemini.resumeTimers();
        }
        GeminiBridge.flushCookies();
        // '알 수 없는 앱 설치' 설정에서 돌아오면 다운로드된 APK 설치 화면을 이어서 연다.
        if (pendingInstallApk != null && pendingInstallApk.exists() && AppUpdater.canRequestPackageInstalls(this)) {
            File apk = pendingInstallApk;
            pendingInstallApk = null;
            proceedToInstall(apk);
        }
        if (voiceStandbyEnabled) {
            maybeResumeStandby(700);
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (activeInstance == this) activeInstance = null;
        stopRoutineTicker();
        cancelStandbyResume();
        if (voiceHelper != null && voiceHelper.isListening()) {
            voiceHelper.stopListening();
        }
        // v1.3 상주 유지: onPause에서 webGemini.pauseTimers()를 호출하지 않는다.
        // 로그인 세션(쿠키)만 플러시해 다음 실행 때도 로그인 상태를 유지한다.
        GeminiBridge.flushCookies();
        super.onPause();
    }

    private void capturePhoto() {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "aiglass_" + System.currentTimeMillis() + ".jpg");
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            latestPhotoUri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);

            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, latestPhotoUri);
            startActivityForResult(intent, REQ_TAKE_PHOTO);
        } catch (Exception e) {
            latestPhotoUri = null;
            pendingVoicePrompt = null;
            logAction("카메라 실행 실패: " + e.getMessage());
        }
    }

    private void recordVideo() {
        try {
            Intent intent = new Intent(MediaStore.ACTION_VIDEO_CAPTURE);
            startActivityForResult(intent, REQ_RECORD_VIDEO);
        } catch (Exception e) {
            logAction("동영상 촬영 실행 실패: " + e.getMessage());
        }
    }

    private void toggleAudioRecording() {
        if (!isRecordingAudio) {
            try {
                audioRouter.startBluetoothVoiceRoute();
                File out = new File(getExternalFilesDir(null), "voice_" + System.currentTimeMillis() + ".m4a");
                lastAudioPath = out.getAbsolutePath();
                audioRecorder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ? new MediaRecorder(this)
                        : new MediaRecorder();
                audioRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
                audioRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                audioRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                audioRecorder.setOutputFile(lastAudioPath);
                audioRecorder.prepare();
                audioRecorder.start();
                isRecordingAudio = true;
                logAction("녹음 중: " + out.getName());
                speak("녹음을 시작합니다.");
            } catch (Exception e) {
                logAction("녹음 시작 실패: " + e.getMessage());
            }
        } else {
            try {
                audioRecorder.stop();
                audioRecorder.release();
                audioRecorder = null;
                isRecordingAudio = false;
                audioRouter.stopBluetoothVoiceRoute();
                logAction("녹음 저장 완료: " + lastAudioPath);
                speak("녹음을 저장했습니다.");
            } catch (Exception e) {
                logAction("녹음 종료 실패: " + e.getMessage());
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == GeminiBridge.REQ_WEB_FILE_CHOOSER) {
            GeminiBridge.handleFileChooserResult(resultCode, data);
            return;
        }

        if (requestCode == REQ_TAKE_PHOTO) {
            if (resultCode == RESULT_OK && latestPhotoUri != null) {
                ivPreview.setImageURI(latestPhotoUri);
                speak("사진을 찍었습니다.");

                if (pendingVoicePrompt != null) {
                    String prompt = pendingVoicePrompt;
                    pendingVoicePrompt = null;
                    sendPromptToInAppGemini(latestPhotoUri, prompt);
                } else if (PhotoAutoPolicy.shouldAutoSend(photoAutoMode)) {
                    // v1.3: 별도 버튼 없이도 새 사진을 상주 Gemini로 자동 전송
                    autoSendPhoto(latestPhotoUri);
                } else {
                    logAction("사진 촬영 완료. 퀵 독의 번역/앞 설명/글자 인식을 누르면 상주 Gemini로 보냅니다.");
                }
            } else {
                if (latestPhotoUri != null) {
                    try {
                        getContentResolver().delete(latestPhotoUri, null, null);
                    } catch (Exception ignored) {
                    }
                    latestPhotoUri = null;
                }
                pendingVoicePrompt = null;
                logAction("사진 촬영이 취소되었습니다.");
            }
            return;
        }

        if (requestCode == REQ_RECORD_VIDEO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            logAction("녹화 완료: " + data.getData());
            speak("영상 녹화를 완료했습니다.");
        }
    }

    private void speak(String text) {
        if (tts == null || text == null || text.isEmpty()) return;
        if (voiceHelper != null && voiceHelper.isListening()) {
            // TTS 발화 동안 음성 대기 잠시 일시정지 (발화 완료 후 자동 재개)
            voiceHelper.stopListening();
        }
        cancelStandbyResume();
        ttsBusy = true;
        String utteranceId = TTS_UTTERANCE_PREFIX + (++utteranceCounter);
        int result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId);
        if (result == TextToSpeech.ERROR) {
            ttsBusy = false;
        }
    }

    private void onTtsFinished(String utteranceId) {
        if (utteranceId == null || !utteranceId.startsWith(TTS_UTTERANCE_PREFIX)) return;
        mainHandler.postDelayed(() -> {
            if (tts != null && tts.isSpeaking()) return;
            ttsBusy = false;
            if (voiceStandbyEnabled && resumed) {
                maybeResumeStandby(350);
            }
        }, 150);
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS && tts != null) {
            tts.setLanguage(Locale.KOREAN);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override
                public void onStart(String utteranceId) {
                }

                @Override
                public void onDone(String utteranceId) {
                    onTtsFinished(utteranceId);
                }

                @Override
                public void onError(String utteranceId) {
                    onTtsFinished(utteranceId);
                }

                @Override
                public void onStop(String utteranceId, boolean interrupted) {
                    onTtsFinished(utteranceId);
                }
            });
        }
    }

    private void requestAppPermissions() {
        List<String> needed = new ArrayList<>();
        String[] base = {
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO
        };
        for (String p : base) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                needed.add(p);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            String[] ble = {
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT
            };
            for (String p : ble) {
                if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                    needed.add(p);
                }
            }
        } else {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (activeInstance == this) activeInstance = null;
        stopRoutineTicker();
        cancelStandbyResume();
        if (voiceHelper != null) {
            voiceHelper.release();
        }
        if (audioRouter != null) {
            audioRouter.stopBluetoothVoiceRoute();
        }
        if (activeTransport != null) {
            activeTransport.disconnect();
        }
        if (bleTransport != null) {
            bleTransport.disconnect();
        }
        if (audioRecorder != null) {
            audioRecorder.release();
            audioRecorder = null;
        }
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        GeminiBridge.setResponseListener(null);
        GeminiBridge.release();
        super.onDestroy();
    }
}
