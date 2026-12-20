# AI Glass Companion (`com.way2789.aiglass`)

중국산 AI 글래스 연동 안드로이드 컴패니언 앱 (`v1.3`, `versionCode 4`).
Gemini 웹과 협업해 설계·검토·구현했으며, 외부 라이브러리나 Gemini API 키 없이 순수 Android SDK로 동작합니다.

- **APK 다운로드**: [`dist/AIGlassCompanion.apk`](https://github.com/way2789/Ai-glasses-/raw/main/dist/AIGlassCompanion.apk)
- **버전 정보(앱 내 업데이트 확인용)**: [`dist/version.json`](https://raw.githubusercontent.com/way2789/Ai-glasses-/main/dist/version.json)

## v1.3 변경사항 — Gemini 상주 · 음성/사진 자동 연동
- **앱 내 Gemini 상주**: `webGemini`가 앱 실행 내내 항상 살아있는 메인 레이어로 상주합니다(앱 시작과 동시에 로딩, 어떤 탭에서도 `GONE`으로 만들지 않음). 홈·기억·BLE는 WebView 위에 덮이는 오버레이이고, 하단의 **리퀴드 글래스 상주 퀵 독**(사진 · 음성 · 번역 · 앞 설명 · 글자 인식 · 기억 · BLE)으로 어디서든 바로 실행하거나 전환합니다. `CookieManager.flush()` + DOM storage/캐시 유지로 로그인 세션이 재실행 후에도 남으며, `onPause`에서도 `pauseTimers()`를 호출하지 않습니다.
- **상시 음성 대기(핸즈프리 연속 듣기)**: 상주 바의 `음성 대기 ON/OFF` 토글. 켜 두면 음성 인식이 끝나고 TTS 발화가 끝난 뒤 자동으로 다시 듣기 대기로 돌아갑니다.
- **음성 자동 라우팅 확장** (`VoiceCommandHelper` + `core/VoiceCommandRouter`):
  - `REMEMBER` — "기억해...", "메모..." → `MemoryStore` 저장 + TTS 안내
  - `TRANSLATE` — "번역...", "영어로...", "일본어로...", "무슨 뜻..." → 최신 사진이 있으면 사진과 함께, 없으면 발화 문장을 번역 프롬프트로 상주 Gemini에 자동 전달
  - `DESCRIBE` — "앞에 뭐...", "설명해...", "보여..." → 사진+설명 프롬프트 자동 전달(사진 없으면 촬영 후 전달)
  - `RECOGNIZE` — "글자...", "읽어줘...", "사물..." → 사진+OCR/사물 인식 프롬프트 자동 전달
  - `GENERAL_GEMINI` — 키워드에 걸리지 않는 **자유 발화 전체를 버리지 않고 그대로 상주 Gemini에 자동 전송**
  - BLE/오디오 스트림용 `MainActivity.onExternalAudioRecognized(String text)` 진입점 추가
- **사진 자동 수신·자동 처리**: 상주 바의 `사진 자동: 끄기 / 자동 설명 / 자동 번역` 토글(기본 `자동 설명`). 폰 카메라 촬영(`REQ_TAKE_PHOTO`) 또는 `BleGlassesTransport`의 `onPhotoReceived(Uri)` 콜백으로 새 사진이 들어오면 별도 버튼 없이 상주 Gemini에 사진+모드별 프롬프트를 즉시 전송합니다. BLE 사진 패킷 수신 훅(`AGPH` START/DATA/END 프레이밍, 단일 JPEG 허용)과 `ApkFileProvider`의 `glass_photo` 서빙 경로도 추가했습니다.
- **Gemini 응답 자동 TTS 읽기**: 상주 바의 `응답 읽기 ON/OFF` 토글(기본 ON). Gemini WebView에 `MutationObserver`를 주입해 새 응답이 안정화(약 1.4초)되면 `@JavascriptInterface`(`AndroidGeminiBridge.onGeminiResponse`)로 텍스트를 넘겨 TTS로 읽습니다. 발화 동안 음성 대기는 잠시 멈췄다가 완료 후 재개되고, 같은 응답·사용자 프롬프트 메아리는 걸러냅니다.
- **버전**: `versionCode 4`, `versionName 1.3` — 헤더 `v1.3 · 업데이트` 버튼은 `PackageInfo`에서 버전을 동적으로 읽습니다.

## v1.2 변경사항
- **외부 앱 이탈 차단**: `ACTION_SEND`로 공식 Gemini 앱(`com.google.android.apps.bard`)을 띄우던 경로를 제거했습니다. Gemini WebView의 `shouldOverrideUrlLoading`에서 `intent://`, `market://`, `bard://` 등 비-HTTP(S) 스킴은 전부 차단하고, `http://`·`https://`(구글 로그인·Gemini 웹)만 앱 안 WebView에서 엽니다 (`core/GeminiWebPolicy`).
- **인앱 Gemini 통합 실행**: 홈의 `앞 설명`·`번역`·`글자·사물 인식` 버튼과 음성 명령이 앱 내 Gemini 탭으로 전환해 프롬프트를 Gemini 입력창에 자동 입력·전송합니다. 촬영 사진은 `onShowFileChooser` 자동 첨부(`pendingAutoAttachUri`)로 업로드하고, 첨부가 끝나면 전송 버튼을 자동으로 누릅니다. 프롬프트는 클립보드에도 복사됩니다.
- **앱 내 업데이트**: 헤더의 `v1.2 · 업데이트` 버튼(앱 시작 시 1회 자동 확인)으로 `dist/version.json`을 확인하고, 새 버전이 있으면 APK를 내려받아 `ApkFileProvider`(순수 SDK `ContentProvider`)를 통해 시스템 설치 화면을 엽니다. Android 8.0+에서는 `알 수 없는 앱 설치` 권한을 먼저 안내합니다.

## 주요 기능
1. **Apple 스타일 Liquid Glass UI**
   - **Gemini(상주 기본 화면)**: 앱 내 `WebView` (`https://gemini.google.com/app`, 구글 계정 로그인 유지, `onShowFileChooser` 사진 첨부, 외부 앱 스킴 차단, 응답 자동 TTS)
   - **홈(오버레이)**: 캡처 미리보기, 사진 촬영·동영상 녹화·음성 녹음(AAC `.m4a`), 핸즈프리 음성 명령(`SpeechRecognizer` + `TTS`), 인앱 Gemini 즉시 분석 버튼
   - **기억(오버레이)**: 온디바이스 `MemoryStore` (`memories.json`) — 메모/음성 기억 저장, 실시간 검색, 탭 시 TTS 읽어주기, 길게 눌러 삭제
   - **BLE(오버레이)**: `BleGlassesTransport` — 주변 BLE 글래스 스캔(10초), GATT 서비스/캐릭터리스틱 UUID 전체 덤프 및 복사, CCCD `0x2902` Notify/Indicate 구독, `writeCommand` 패킷 전송, BLE 이미지 패킷 수신 훅(`onPhotoReceived`), `BluetoothAudioRouter` HFP/BLE 통화 오디오 라우팅
   - **상주 바**: 리퀴드 글래스 퀵 독(사진·음성·번역·앞 설명·글자 인식·기억·BLE) + `음성 대기` / `사진 자동` / `응답 읽기` 토글
2. **Gemini 연동 (API 키 없음, 전부 앱 안에서 해결)**
   - 상주 Gemini WebView에 프롬프트 자동 입력 + 사진 자동 첨부 + 전송 (외부 Gemini 앱/브라우저로 나가지 않음)
   - 프롬프트는 클립보드에도 복사되어 실패 시 수동 붙여넣기 가능
3. **BLE 글래스 사진 패킷 프레이밍(v1.3 예약)**
   - `AGPH` + `0x01`(START, 4바이트 big-endian 전체 크기) / `0x02`(DATA 청크) / `0x03`(END), 또는 JPEG SOI(`FF D8 FF`) 단일 패킷
   - 조립된 사진은 `cacheDir/glass_photos/glass_<ts>.jpg`로 저장 후 `content://com.way2789.aiglass.apkprovider/glass_photo/<name>` URI로 `onPhotoReceived(Uri)`에 전달

## 빌드 방법 (Gradle 없음)
```bash
cd work/ai-glass-companion
bash test/run_tests.sh       # 순수 Java 코어 테스트 (GeminiWebPolicy, VoiceCommandRouter, PhotoAutoPolicy, ResponseTextPolicy)
bash build.sh                 # dist/AIGlassCompanion.apk 생성 및 서명 + downloads/AIGlassCompanion.apk 복사
```
- 툴체인: `/workspace/.local/apkbuild` (JDK 17, Android SDK 34, `aapt2` / `javac` / `d8` / `zipalign` / `apksigner`)
- `private/signing.keystore`는 `.gitignore`로 제외됩니다.
