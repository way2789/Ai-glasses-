# AI Glass Companion (`com.way2789.aiglass`)

중국산 AI 글래스 연동 안드로이드 컴패니언 앱 (`v1.2`, `versionCode 3`).
Gemini 웹과 협업해 설계·검토·구현했으며, 외부 라이브러리나 Gemini API 키 없이 순수 Android SDK로 동작합니다.

- **APK 다운로드**: [`dist/AIGlassCompanion.apk`](https://github.com/way2789/Ai-glasses-/raw/main/dist/AIGlassCompanion.apk)
- **버전 정보(앱 내 업데이트 확인용)**: [`dist/version.json`](https://raw.githubusercontent.com/way2789/Ai-glasses-/main/dist/version.json)

## v1.2 변경사항
- **외부 앱 이탈 차단**: `ACTION_SEND`로 공식 Gemini 앱(`com.google.android.apps.bard`)을 띄우던 경로를 제거했습니다. Gemini WebView의 `shouldOverrideUrlLoading`에서 `intent://`, `market://`, `bard://` 등 비-HTTP(S) 스킴은 전부 차단하고, `http://`·`https://`(구글 로그인·Gemini 웹)만 앱 안 WebView에서 엽니다 (`core/GeminiWebPolicy`).
- **인앱 Gemini 통합 실행**: 홈의 `앞 설명`·`번역`·`글자·사물 인식` 버튼과 음성 명령이 앱 내 Gemini 탭으로 전환해 프롬프트를 Gemini 입력창에 자동 입력·전송합니다. 촬영 사진은 `onShowFileChooser` 자동 첨부(`pendingAutoAttachUri`)로 업로드하고, 첨부가 끝나면 전송 버튼을 자동으로 누릅니다. 프롬프트는 클립보드에도 복사됩니다.
- **앱 내 업데이트**: 헤더의 `v1.2 · 업데이트` 버튼(앱 시작 시 1회 자동 확인)으로 `dist/version.json`을 확인하고, 새 버전이 있으면 APK를 내려받아 `ApkFileProvider`(순수 SDK `ContentProvider`)를 통해 시스템 설치 화면을 엽니다. Android 8.0+에서는 `알 수 없는 앱 설치` 권한을 먼저 안내합니다.

## 주요 기능
1. **Apple 스타일 Liquid Glass UI (4개 탭)**
   - **홈**: 캡처 미리보기, 사진 촬영·동영상 녹화·음성 녹음(AAC `.m4a`), 핸즈프리 음성 명령(`SpeechRecognizer` + `TTS`), 인앱 Gemini 즉시 분석("이 앞에 뭐가 있어?", 번역, 글자·사물 인식), 업데이트 버튼
   - **Gemini**: 앱 내 `WebView` (`https://gemini.google.com/app`, 구글 계정 로그인 + `onShowFileChooser` 사진 첨부, 외부 앱 스킴 차단)
   - **기억**: 온디바이스 `MemoryStore` (`memories.json`) — 메모/음성 기억 저장, 실시간 검색, 탭 시 TTS 읽어주기, 길게 눌러 삭제
   - **BLE**: `BleGlassesTransport` — 주변 BLE 글래스 스캔(10초), GATT 서비스/캐릭터리스틱 UUID 전체 덤프 및 복사, CCCD `0x2902` Notify/Indicate 구독, `writeCommand` 패킷 전송, `BluetoothAudioRouter` HFP/BLE 통화 오디오 라우팅
2. **Gemini 연동 (API 키 없음, 전부 앱 안에서 해결)**
   - 앱 내 Gemini WebView에 프롬프트 자동 입력 + 사진 자동 첨부 + 전송 (외부 Gemini 앱/브라우저로 나가지 않음)
   - 프롬프트는 클립보드에도 복사되어 실패 시 수동 붙여넣기 가능

## 빌드 방법 (Gradle 없음)
```bash
cd work/ai-glass-companion
bash test/run_tests.sh       # 순수 Java 코어 테스트 (GeminiWebPolicy)
bash build.sh                 # dist/AIGlassCompanion.apk 생성 및 서명
```
- 툴체인: `/workspace/.local/apkbuild` (JDK 17, Android SDK 34, `aapt2` / `javac` / `d8` / `zipalign` / `apksigner`)
- `private/signing.keystore`는 `.gitignore`로 제외됩니다.
