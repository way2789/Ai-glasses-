# AI Glass Companion (`com.way2789.aiglass`)

중국산 AI 글래스 연동 안드로이드 컴패니언 앱 (`v1.1`, `versionCode 2`).
Gemini 웹과 협업해 설계·검토·구현했으며, 외부 라이브러리나 Gemini API 키 없이 순수 Android SDK로 동작합니다.

- **APK 다운로드**: [`dist/AIGlassCompanion.apk`](https://github.com/way2789/Ai-glasses-/raw/main/dist/AIGlassCompanion.apk)

## 주요 기능
1. **Apple 스타일 Liquid Glass UI (4개 탭)**
   - **홈**: 캡처 미리보기, 사진 촬영·동영상 녹화·음성 녹음(AAC `.m4a`), 핸즈프리 음성 명령(`SpeechRecognizer` + `TTS`), Gemini 즉시 분석("이 앞에 뭐가 있어?", 번역, 글자·사물 인식)
   - **Gemini**: 앱 내 `WebView` (`https://gemini.google.com/app`, 구글 계정 로그인 + `onShowFileChooser` 사진 첨부)
   - **기억**: 온디바이스 `MemoryStore` (`memories.json`) — 메모/음성 기억 저장, 실시간 검색, 탭 시 TTS 읽어주기, 길게 눌러 삭제
   - **BLE**: `BleGlassesTransport` — 주변 BLE 글래스 스캔(10초), GATT 서비스/캐릭터리스틱 UUID 전체 덤프 및 복사, CCCD `0x2902` Notify/Indicate 구독, `writeCommand` 패킷 전송, `BluetoothAudioRouter` HFP/BLE 통화 오디오 라우팅
2. **Gemini 연동 (API 키 없음)**
   - 공식 Gemini 앱(`com.google.android.apps.bard`)으로 `ACTION_SEND` 이미지+프롬프트 공유 + 클립보드 자동 복사
   - 미설치 기기에서는 Android 공유 선택창으로 폴백

## 빌드 방법 (Gradle 없음)
```bash
cd work/ai-glass-companion
bash build.sh                 # dist/AIGlassCompanion.apk 생성 및 서명
```
- 툴체인: `/workspace/.local/apkbuild` (JDK 17, Android SDK 34, `aapt2` / `javac` / `d8` / `zipalign` / `apksigner`)
- `private/signing.keystore`는 `.gitignore`로 제외됩니다.
