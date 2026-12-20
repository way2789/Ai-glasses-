package com.way2789.aiglass;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothDevice;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.webkit.WebView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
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

    private TextView tvTransportStatus;
    private TextView tvActionLog;
    private ImageView ivPreview;
    private Button btnCheckUpdate;

    private View tabHome, tabGeminiWeb, tabMemory, tabBle;
    private Button navHome, navWeb, navMemory, navBle;

    private WebView webGemini;

    private EditText etMemoryInput, etMemorySearch;
    private ArrayAdapter<MemoryStore.MemoryItem> memoryAdapter;
    private final List<MemoryStore.MemoryItem> currentMemories = new ArrayList<>();
    private MemoryStore memoryStore;

    private TextView tvGattUuids;
    private ArrayAdapter<String> bleAdapter;
    private final List<BluetoothDevice> bleDevices = new ArrayList<>();
    private final List<String> bleLabels = new ArrayList<>();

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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        memoryStore = new MemoryStore(this);
        tts = new TextToSpeech(this, this);
        activeTransport = new PhonePreviewTransport();
        bleTransport = new BleGlassesTransport(this);
        audioRouter = new BluetoothAudioRouter(this);

        bindViews();
        setupNavigation();
        setupVoiceHelper();
        setupHomeActions();
        setupMemoryTab();
        setupBleTab();
        setupUpdateUi();
        GeminiBridge.setupGeminiWebView(this, webGemini);

        tvTransportStatus.setText("모드: " + activeTransport.getModeName());
        requestAppPermissions();

        // 앱 시작 시 1회 백그라운드로 새 버전 확인
        webGemini.postDelayed(() -> checkForUpdates(true), 800);
    }

    private void bindViews() {
        tvTransportStatus = findViewById(R.id.tvTransportStatus);
        tvActionLog = findViewById(R.id.tvActionLog);
        ivPreview = findViewById(R.id.ivPreview);

        tabHome = findViewById(R.id.tabHome);
        tabGeminiWeb = findViewById(R.id.tabGeminiWeb);
        tabMemory = findViewById(R.id.tabMemory);
        tabBle = findViewById(R.id.tabBle);

        navHome = findViewById(R.id.navHome);
        navWeb = findViewById(R.id.navWeb);
        navMemory = findViewById(R.id.navMemory);
        navBle = findViewById(R.id.navBle);

        webGemini = findViewById(R.id.webGemini);
        etMemoryInput = findViewById(R.id.etMemoryInput);
        etMemorySearch = findViewById(R.id.etMemorySearch);
        tvGattUuids = findViewById(R.id.tvGattUuids);
        btnCheckUpdate = findViewById(R.id.btnCheckUpdate);
    }

    private void setupNavigation() {
        navHome.setOnClickListener(v -> switchTab(0));
        navWeb.setOnClickListener(v -> switchTab(1));
        navMemory.setOnClickListener(v -> {
            switchTab(2);
            refreshMemoryList(etMemorySearch.getText().toString());
        });
        navBle.setOnClickListener(v -> switchTab(3));
    }

    private void switchTab(int index) {
        tabHome.setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        tabGeminiWeb.setVisibility(index == 1 ? View.VISIBLE : View.GONE);
        tabMemory.setVisibility(index == 2 ? View.VISIBLE : View.GONE);
        tabBle.setVisibility(index == 3 ? View.VISIBLE : View.GONE);

        Button[] buttons = {navHome, navWeb, navMemory, navBle};
        for (int i = 0; i < buttons.length; i++) {
            buttons[i].setBackgroundResource(i == index ? R.drawable.bg_glass_capsule_accent : android.R.color.transparent);
            buttons[i].setTextColor(i == index ? 0xFFFFFFFF : 0xCCFFFFFF);
        }
    }

    private void setupVoiceHelper() {
        voiceHelper = new VoiceCommandHelper(this, new VoiceCommandHelper.VoiceListener() {
            @Override
            public void onListeningState(boolean listening, String message) {
                tvActionLog.setText(message);
            }

            @Override
            public void onCommandParsed(VoiceCommandHelper.CommandType type, String rawText, String payload) {
                audioRouter.stopBluetoothVoiceRoute();
                tvActionLog.setText("음성 인식: \"" + rawText + "\"");
                switch (type) {
                    case REMEMBER:
                        String memo = payload.isEmpty() ? rawText : payload;
                        memoryStore.add(memo, latestPhotoUri != null ? latestPhotoUri.toString() : "");
                        speak("기억했습니다. " + memo);
                        break;
                    case DESCRIBE:
                        runPromptWithPhoto(GeminiBridge.PROMPT_DESCRIBE);
                        break;
                    case TRANSLATE:
                        runPromptWithPhoto(GeminiBridge.PROMPT_TRANSLATE);
                        break;
                    case RECOGNIZE:
                        runPromptWithPhoto(GeminiBridge.PROMPT_RECOGNIZE);
                        break;
                    case UNKNOWN:
                    default:
                        speak("명령을 이해하지 못했습니다. 기억해, 앞에 뭐 있어, 번역, 글자 인식 중에서 말씀해 주세요.");
                        break;
                }
            }

            @Override
            public void onError(String errorMessage) {
                audioRouter.stopBluetoothVoiceRoute();
                tvActionLog.setText(errorMessage);
            }
        });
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

    /** 모든 Gemini 요청은 앱 내 Gemini 탭(WebView)으로만 전달한다. 외부 앱/브라우저를 띄우지 않는다. */
    private void sendPromptToInAppGemini(Uri imageUri, String prompt) {
        switchTab(1);
        GeminiBridge.sendToInAppGemini(this, webGemini, imageUri, prompt);
        if (imageUri != null) {
            tvActionLog.setText("인앱 Gemini 탭으로 사진과 프롬프트를 전달했습니다. (외부 앱으로 나가지 않음)");
        } else {
            tvActionLog.setText("인앱 Gemini 탭으로 프롬프트를 전달했습니다. 사진은 Gemini 입력창에서 첨부할 수 있어요.");
        }
    }

    private void setupHomeActions() {
        findViewById(R.id.btnPhoto).setOnClickListener(v -> capturePhoto());
        findViewById(R.id.btnVideo).setOnClickListener(v -> recordVideo());
        findViewById(R.id.btnAudio).setOnClickListener(v -> toggleAudioRecording());

        View btnQuick = findViewById(R.id.btnQuickRemember);
        btnQuick.setOnClickListener(v -> {
            if (voiceHelper.isListening()) {
                voiceHelper.stopListening();
            } else {
                audioRouter.startBluetoothVoiceRoute();
                voiceHelper.startListening();
            }
        });
        btnQuick.setOnLongClickListener(v -> {
            String path = latestPhotoUri != null ? latestPhotoUri.toString() : "";
            String memo = latestPhotoUri != null ? "방금 촬영한 장면 기억" : "빠른 기억";
            memoryStore.add(memo, path);
            speak("현재 장면을 기억 저장소에 추가했습니다.");
            tvActionLog.setText("기억 저장 완료: " + memo);
            return true;
        });

        // 사진이 있으면 사진+프롬프트, 없으면 텍스트 프롬프트만 인앱 Gemini 탭으로 보낸다.
        findViewById(R.id.btnDescribe).setOnClickListener(v -> sendPromptToInAppGemini(latestPhotoUri, GeminiBridge.PROMPT_DESCRIBE));
        findViewById(R.id.btnTranslate).setOnClickListener(v -> sendPromptToInAppGemini(latestPhotoUri, GeminiBridge.PROMPT_TRANSLATE));
        findViewById(R.id.btnRecognize).setOnClickListener(v -> sendPromptToInAppGemini(latestPhotoUri, GeminiBridge.PROMPT_RECOGNIZE));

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
            }

            @Override
            public void onGattDumpReady(String uuidReport) {
                tvGattUuids.setText(uuidReport);
            }

            @Override
            public void onNotificationReceived(String uuid, String hexData) {
                tvActionLog.setText("BLE 수신 [" + uuid + "]: " + hexData);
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
            tvActionLog.setText("최신 버전 확인 중…");
        }
        AppUpdater.checkLatestAsync(this, (latest, currentCode, currentName, error) -> {
            updateCheckRunning = false;
            restoreUpdateButton();
            if (error != null) {
                if (!silent) {
                    tvActionLog.setText("업데이트 확인 실패: " + error);
                    Toast.makeText(this, "업데이트 확인 실패: " + error, Toast.LENGTH_SHORT).show();
                }
                return;
            }
            if (latest == null || latest.versionCode <= currentCode) {
                if (!silent) {
                    tvActionLog.setText("최신 버전입니다 (v" + currentName + ")");
                    Toast.makeText(this, "최신 버전입니다 (v" + currentName + ")", Toast.LENGTH_SHORT).show();
                }
                return;
            }

            tvActionLog.setText("새 버전 v" + latest.versionName + " 발견! 업데이트 버튼을 누르거나 아래에서 진행하세요.");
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
        tvActionLog.setText("v" + info.versionName + " 업데이트 다운로드 중…");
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
                tvActionLog.setText("업데이트 다운로드 완료. 설치 화면을 엽니다.");
                proceedToInstall(apkFile);
            }

            @Override
            public void onError(String message) {
                updateDownloadRunning = false;
                restoreUpdateButton();
                tvActionLog.setText("업데이트 다운로드 실패: " + message);
                Toast.makeText(MainActivity.this, "업데이트 다운로드 실패: " + message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void proceedToInstall(File apkFile) {
        if (apkFile == null || !apkFile.exists()) {
            tvActionLog.setText("업데이트 파일을 찾을 수 없습니다.");
            return;
        }
        if (!AppUpdater.canRequestPackageInstalls(this)) {
            pendingInstallApk = apkFile;
            tvActionLog.setText("설정에서 '알 수 없는 앱 설치'를 허용하면 바로 설치 화면이 열립니다.");
            Toast.makeText(this, "이 앱의 '알 수 없는 앱 설치'를 허용해 주세요.", Toast.LENGTH_LONG).show();
            AppUpdater.openUnknownAppSourcesSettings(this);
            return;
        }
        pendingInstallApk = null;
        try {
            AppUpdater.installApk(this, apkFile);
        } catch (Exception e) {
            tvActionLog.setText("설치 화면을 열 수 없습니다: " + e.getMessage());
            Toast.makeText(this, "설치 화면을 열 수 없습니다: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // '알 수 없는 앱 설치' 설정에서 돌아오면 다운로드된 APK 설치 화면을 이어서 연다.
        if (pendingInstallApk != null && pendingInstallApk.exists() && AppUpdater.canRequestPackageInstalls(this)) {
            File apk = pendingInstallApk;
            pendingInstallApk = null;
            proceedToInstall(apk);
        }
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
            tvActionLog.setText("카메라 실행 실패: " + e.getMessage());
        }
    }

    private void recordVideo() {
        try {
            Intent intent = new Intent(MediaStore.ACTION_VIDEO_CAPTURE);
            startActivityForResult(intent, REQ_RECORD_VIDEO);
        } catch (Exception e) {
            tvActionLog.setText("동영상 촬영 실행 실패: " + e.getMessage());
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
                tvActionLog.setText("녹음 중: " + out.getName());
                speak("녹음을 시작합니다.");
            } catch (Exception e) {
                tvActionLog.setText("녹음 시작 실패: " + e.getMessage());
            }
        } else {
            try {
                audioRecorder.stop();
                audioRecorder.release();
                audioRecorder = null;
                isRecordingAudio = false;
                audioRouter.stopBluetoothVoiceRoute();
                tvActionLog.setText("녹음 저장 완료: " + lastAudioPath);
                speak("녹음을 저장했습니다.");
            } catch (Exception e) {
                tvActionLog.setText("녹음 종료 실패: " + e.getMessage());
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
                } else {
                    tvActionLog.setText("사진 촬영 완료. 아래 Gemini 버튼으로 바로 분석하세요.");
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
                tvActionLog.setText("사진 촬영이 취소되었습니다.");
            }
            return;
        }

        if (requestCode == REQ_RECORD_VIDEO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            tvActionLog.setText("녹화 완료: " + data.getData());
            speak("영상 녹화를 완료했습니다.");
        }
    }

    private void speak(String text) {
        if (tts != null && text != null && !text.isEmpty()) {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "aiglass_tts");
        }
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS && tts != null) {
            tts.setLanguage(Locale.KOREAN);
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
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    @Override
    protected void onDestroy() {
        if (voiceHelper != null) {
            voiceHelper.release();
        }
        if (audioRouter != null) {
            audioRouter.stopBluetoothVoiceRoute();
        }
        if (activeTransport != null) {
            activeTransport.disconnect();
        }
        if (audioRecorder != null) {
            audioRecorder.release();
            audioRecorder = null;
        }
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        GeminiBridge.release();
        super.onDestroy();
    }
}
