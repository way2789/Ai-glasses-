# AI Glass Companion (`com.way2789.aiglass`)

중국산 AI 글래스 연동 안드로이드 컴패니언 앱 (`v1.8`, `versionCode 9`).
M88 AI 스마트 글래스(HeyCyan / Oudmon 플랫폼)의 BLE 프로토콜을 기본 지원하며, v1.7부터 Gemini REST API 직접 연동 모드를, v1.8부터 겹침·반투명 비침이 없는 Apple iOS 다크 모드 3단 불투명 레이아웃을 제공합니다.
Gemini 웹과 협업해 설계·검토·구현했으며, 외부 라이브러리 없이 순수 Android SDK로 동작합니다.

- **APK 다운로드**: [`dist/AIGlassCompanion.apk`](https://github.com/way2789/Ai-glasses-/raw/main/dist/AIGlassCompanion.apk)
- **버전 정보(앱 내 업데이트 확인용)**: [`dist/version.json`](https://raw.githubusercontent.com/way2789/Ai-glasses-/main/dist/version.json)

## v1.8 변경사항 — 겹침·반투명 비침 완전 제거 · iOS 다크 모드 3단 불투명 레이아웃
- **겹침 없는 세로 3단 레이아웃 (`res/layout/activity_main.xml`)**:
  - 루트를 Z-레이어 `FrameLayout`에서 세로 `LinearLayout`(`match_parent` × `match_parent`)으로 전면 개편했습니다. 이제 화면은 **서로 겹치지 않는 3개의 행**으로만 구성됩니다.
    1. **상단 바 (`topOverlay`, 고정)**: `M88 연결/배터리` 배지 · `[Web | API]` 세그먼트 스위치 · `v1.8 · 업데이트` · `⚙ 설정` + 바로 아래 상태 배지 줄(`로그인 필요 → 바로 로그인`, `API · 모델`, 일시 알림).
    2. **중앙 본문 (`canvasLayer`, `layout_height="0dp"` · `layout_weight="1"`)**: `WebView` / `API 채팅` / `홈` / `기억` / `루틴` / `BLE` 중 **선택된 탭 1개만 `VISIBLE`, 나머지는 전부 `GONE`**입니다(`switchTab`). 상주 Gemini `WebView`도 `GONE`일 뿐 destroy하지 않아 세션·쿠키·로딩 상태가 그대로 유지되며, 다른 탭 뒤로 비쳐 보이는 레이어가 0%입니다.
    3. **자막 카드 + 하단 독 + 탭 바 (`bottomShell`, 고정)**: 실시간 번역 자막 카드(표시될 때만 본문과 독 사이 공간을 차지) + 컴팩트/확장 독 + iOS 스타일 탭 바. 독이 펼쳐지면 중앙 본문이 그만큼 줄어들 뿐 절대 겹치지 않습니다.
  - 이전 레이어 구조에 있던 대형 겹침용 패딩(`apiChatContainer` 상단 104dp·하단 140dp, 오버레이 패널 상단 64dp·하단 136dp 마진)을 모두 제거하고 정상 여백(12dp~16dp)으로 원복했습니다.
  - 시스템 바/노치/키보드 인셋은 `GlassUiHelper.setupStackedShell(...)`에서 고정된 상단·하단 영역의 패딩으로만 반영합니다(키보드가 올라오면 하단 독이 키보드 위로 올라가고 본문이 줄어듦).
- **반투명 비침 제거 — 애플 iOS 다크 모드 팔레트 (`res/values/colors.xml`, `res/drawable/*.xml`)**:
  - 모든 표면을 **완전 불투명(`#FF...`)**으로 교체했습니다: 딥 스페이스 배경 `#0B0D13`/`#11131A`, 카드·바 `#1C1C1E`, 도크 `#24262B → #1C1C1E`, 입력·보조 버튼 `#2C2C2E`, 1dp 헤어라인 `#22FFFFFF`/`#2EFFFFFF`/`#38FFFFFF`, 큰 라운드 18~24dp.
  - 포인트 컬러는 애플 시스템 블루 `#0A84FF`(주요 버튼·선택된 세그먼트·활성 탭·사용자 말풍선), 그린 `#30D158`(저장된 API 키 상태), 레드 `#FF453A`(API 대화 비우기)를 사용합니다.
  - `bg_glass_pill`, `bg_glass_dock`, `bg_glass_card`, `bg_glass_panel`, `bg_glass_subtitle`, `bg_glass_chip`, `bg_glass_capsule`, `bg_glass_input`, `bg_glass_sheet`, `bg_chat_gemini`, `bg_chat_user` 등에서 반투명 알파(`#B8`, `#C4`, `#CC`, `#D9`, `#E6`, `#F2` 등)와 상단 하이라이트 겹침 레이어를 전부 제거했습니다. `bg_ios_dark.xml`(루트 배경), `bg_segment_active.xml`(선택된 세그먼트), `bg_ios_nav_item.xml`(탭 바 항목) 추가, `bg_ambient_liquid.xml` 삭제.
  - `GlassUiHelper.java`: `applyGlassBlur`/`clearGlassBlur`(API 31+ `RenderEffect` 블러·알파 폴백)를 제거하고, 설정 시트는 완전 불투명 다크 카드(`bg_glass_sheet`)로 띄우며 뒤는 다이얼로그 윈도우의 딤(`FLAG_DIM_BEHIND`, 0.6)으로만 어둡게 처리합니다.
  - `[Web | API]` 세그먼트는 iOS 세그먼트 컨트롤처럼 트랙 `#2C2C2E` 위에 선택 항목만 블루 캡슐로 표시하고, 하단 탭 바는 활성 항목 블루 `#0A84FF` + 굵게 / 나머지 그레이 `#8E8E93`으로 마감했습니다.
- **기능 유지**: v1.7의 모든 기능(WebView `; wv` 제거 · 로그인 직행 · 데스크톱 UA, Gemini API 모드, M88 HeyCyan BLE, 루틴, 기억 검색/내보내기, 빠른 질문 칩, 실시간 번역, 음성 대기, 사진 자동 전송, 앱 내 업데이트)을 그대로 유지합니다.
- **테스트**: `bash test/run_tests.sh` 전체 통과.
- **버전**: `versionCode 9`, `versionName 1.8`.

## v1.7 변경사항 — API 모드 · WebView 랜딩 문제 수정 · Apple Liquid Glass Z-레이어 리뉴얼
> Gemini 3.1 Pro와의 아키텍처 의논 기록: [`gemini_discussions/2026-12-21-v1.7-architecture.md`](gemini_discussions/2026-12-21-v1.7-architecture.md)
- **WebView 랜딩 페이지 문제 수정 (`GeminiWebConfigurator.java`, `GeminiBridge.java`, `core/GeminiWebPolicy.java`)**:
  - 기기 WebView의 실제 Chromium 버전은 유지하고 User-Agent에서 `; wv`·`Version/x.x` 토큰만 제거합니다(`GeminiWebPolicy.sanitizeUserAgent`). 설정에서 **데스크톱 UA 모드**(`(X11; Linux x86_64)`)를 켤 수 있습니다(`desktopUserAgentFrom`).
  - `setSupportMultipleWindows(false)`, `setJavaScriptCanOpenWindowsAutomatically(true)`, `setDomStorageEnabled(true)`, `setDatabaseEnabled(true)`, `CookieManager.setAcceptCookie(true)`, `setAcceptThirdPartyCookies(webView, true)` 적용. `onPageFinished`·`onPause`·`onStop`에서 `CookieManager.flush()`.
  - `accounts.google.com` / `consent.google.com` / `gemini.google.com` 등 Google 호스트는 항상 WebView 내부에서 로드하고 `intent://`·`market://` 차단은 유지합니다.
  - `hasGoogleSessionCookie()`(`SID=` 또는 `__Secure-1PSID=`)와 랜딩 페이지(`/about`, 미로그인 `gemini.google.com` 홈)를 감지해 상단 글래스 배지에 **`로그인 필요 → 바로 로그인`** 버튼을 띄웁니다. 누르면 `https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fgemini.google.com%2Fapp`로 직행합니다.
- **Gemini REST API 직접 연동 모드 (`src/com/way2789/aiglass/ai/`)**
  - `ApiConfigStore.java`: `AndroidKeyStore` AES/GCM/NoPadding 키로 API 키를 암호화 저장. `AiMode`(`WEBVIEW` | `API`), `modelId`(기본 `gemini-2.5-flash`, 프리셋 `gemini-2.5-flash` / `gemini-2.5-pro` / `gemini-2.0-flash` 또는 자유 입력), `systemPrompt`, WebView 데스크톱 UA 토글 저장.
  - `ImageEncoder.java`: 사진을 긴 변 1,024px 이하로 리사이징 + JPEG 78% 압축 + `Base64.NO_WRAP` 인코딩.
  - `GeminiApiClient.java` + 순수 Java `core/GeminiApiJson.java`: `POST https://generativelanguage.googleapis.com/v1beta/models/{modelId}:generateContent`, `Content-Type: application/json; charset=UTF-8`, `x-goog-api-key` 헤더. 요청 바디에 `system_instruction` + 최근 8턴 텍스트 히스토리 + 현재 턴 `inline_data`(JPEG Base64)/`text` + `generation_config`, 응답 텍스트·차단 사유·에러 파싱 및 `latencyMs` 콜백.
  - **API 모드 전용 채팅 화면 (`apiChatContainer`, `ListView` + `ChatAdapter` + `ChatMessage`)**: API 모드 선택 시 WebView는 `GONE`(destroy 없이 세션 유지)되고 깊은 블루-슬레이트 그라데이션 배경의 리퀴드 글래스 채팅 리스트(사용자/Gemini 말풍선, 첨부 사진 썸네일, 응답 시간 `⚡ 1.1s` 배지)가 표시됩니다.
  - **단일 라우터 `dispatchGlassInput(String prompt, Uri photoUri, boolean isLiveTranslate)`**: M88 글래스 사진/음성, 폰 카메라, 실시간 번역, 빠른 질문 칩, 루틴(`GEMINI_PROMPT`)이 모두 현재 모드(API vs WebView)에 따라 동작합니다. API 모드에서는 즉시 `GeminiApiClient`로 응답해 채팅 버블 + 상단 `API · 1.1s` 배지 + 실시간 번역 자막 카드 + TTS 읽기까지 연동됩니다.
- **Apple Liquid Glass Z-레이어 UI 리뉴얼 (`res/drawable/`, `res/layout/`, `ui/GlassUiHelper.java`)**:
  - **Z0 캔버스**: 전체 화면 edge-to-edge (`WebView` ↔ `apiChatContainer` 무중단 전환).
  - **Z1 상단 플로팅 글래스 상태바**: 반투명 다크 프로스트 + 1dp 스페큘러 하이라이트 테두리(`bg_glass_pill.xml`). 좌측 `M88 연결 점 + 배터리`, 중앙 `[Web | API]` 세그먼트 스위치, 우측 `v1.7 · 업데이트` + `⚙ 설정`.
  - **Z1-b 상태 배지**: `로그인 필요 → 바로 로그인`, `API · 1.1s` / `API · 오류`, `M88 사진 수신됨` / `API 응답 · 1.2s` 같은 일시적 알림.
  - **Z2 자막 카드 · Z3 컴팩트/확장 플로팅 독**: 기본은 한 줄 컴팩트 독(📷 사진 · 질문 입력창 + ➤ 전송 · 🎤 마이크 · ▼/▲ 더보기), 펼치면 상태 배지 · 전체 퀵 독 · 모드 토글 · 목표 언어 · 빠른 질문 칩 · 최근 사진 · 로그.
  - **Z4 설정 모달 시트 (`dialog_settings.xml`)**: API 키 마스킹 입력, 모델 프리셋 선택/직접 입력, 시스템 프롬프트, WebView 데스크톱 UA 토글, API 대화 비우기. `GlassUiHelper.java`: `applyPillOutline`, API 31+ `RenderEffect` 백드롭 블러(API 28~30 dim 폴백), `WindowInsets` 상태바/노치/키보드 대응, `attachGlassTap` 쫀득한 터치 피드백.
- **테스트**: `GeminiApiJsonTest` 추가(모델 ID 검증·요청 JSON 생성·히스토리 8턴 제한·응답/에러 파싱·UA 정리/데스크톱 UA/세션 쿠키/랜딩 페이지 판별) 후 `bash test/run_tests.sh` 전체 통과.
- **버전**: `versionCode 8`, `versionName 1.7`.

## v1.6 변경사항 — M88(HeyCyan) BLE 프로토콜 연동
- **대상 기기**: M88 AI 스마트 글래스(HeyCyan / Oudmon 플랫폼). BLE 스캔 목록에서 `M88`, `M88_...`, `M88 Pro`, `M88Pro` 이름의 기기를 `[M88 추천]`으로 라벨링하고 목록 맨 위에 우선 표시합니다(`HeyCyanProtocol.isM88DeviceName`, 대소문자 무시). 그 외 일반 BLE 기기도 기존처럼 함께 표시됩니다.
- **순수 Java 프로토콜 모듈 (`core/HeyCyanProtocol.java`)**:
  - **프레이밍 (`0xBC`)**: `[0] 0xBC` magic · `[1] cmdId` · `[2..3] payloadLength(uint16 LE)` · `[4..5] CRC16/MODBUS(payload)(uint16 LE; 빈 payload는 0xFF 0xFF)` · `[6..] payload`.
  - **CRC16/MODBUS**: 초기값 `0xFFFF`, reflected polynomial `0xA001`, payload 바이트에만 계산 (`crc16Modbus`). 표준 체크값 `"123456789" → 0x4B37` 검증. 참고로 일부 문서가 take photo(`02 01 01`)의 CRC를 `0x5510`으로 적지만, 이 알고리즘으로 계산하면 `0x5010`(LE 바이트 `10 50`)이며 테스트는 `0x5010`을 검증합니다.
  - **`PacketAssembler`**: BLE notify 청크를 이어 붙여 `0xBC` 감지 → `[2..3]` 길이로 `total = payloadLen + 6`까지 버퍼링 → CRC 검증 후 `Packet` 목록 반환. 알 수 없는 cmdId·CRC 불일치·가짜 `0xBC`는 1바이트씩 밀어 재동기화하며, 청크 경계에 걸친 `0xBC`·헤더도 처리합니다.
  - **명령 빌더**: `takePhoto`(`02 01 01`), `takeAiPhoto`(`02 01 06 02 02 02`), `startVideo`/`stopVideo`(`02 01 02`/`03`), `startAudio`/`stopAudio`(`08`/`0C`), `startSpeech`/`stopSpeech`(`07`/`0B`), `startTranslate`/`stopTranslate`(`12`/`13`), `findDevice`(`0D`), `queryMediaCount`(`02 04`), `queryBattery`(`0x42`), `queryDeviceInfo`(`0x43`), `syncTime`(`0x40` LE32), `heartbeat`(`0x45`), `requestThumbnail`(`0xFD` 빈 payload).
  - **응답 파서**: `parseBattery` → `BatteryStatus(level, charging)`, `parseMediaCount` → `MediaCount(images, videos, records)`(`02 04` 헤더 유/무 모두), `parseDeviceInfo` → 펌웨어 문자열(뒤쪽 NUL 제거), `isAiPhotoCapturedEvent`(`0x73` `02 00 0C ...`), `isMicStartedEvent`(`03 01`), `ThumbnailAssembler`(5바이트 헤더 뒤 `FF D8`~`FF D9` JPEG 추출, 여러 패킷·SOI 경계 분할 대응).
- **`BleGlassesTransport` M88 연동**:
  - `onServicesDiscovered`에서 **de5bf728 Serial Port**(`de5bf72a` write / `de5bf729` notify)를 우선 선택하고, 없으면 **6e40fff0 Nordic UART**(`6e400002`/`6e400003`), 그다음 **7905fff0 QCSDK**(`7905fff1`/`7905fff2`)로 폴백합니다. notify는 CCCD `0x2902`로 구독하며, 기존 `subscribeCharacteristic` · `writeCommand` · `onNotificationReceived` · AGPH 사진 훅은 그대로 호환됩니다.
  - 연결 시 MTU 247 요청, 0xBC 패킷은 MTU 기반(최대 244B)으로 청크 분할해 `WRITE_NO_RESPONSE` 순차 전송 큐(`45ms` 간격)로 보냅니다.
  - 알림 구독이 끝나면 **SYNC_TIME · BATTERY · DEVICE_INFO · MEDIA_COUNT를 자동 전송**하고, 연결 중에는 **15초마다 HEARTBEAT**를 보냅니다.
  - 제어 메서드: `sendTakePhoto()`, `sendTakeAiPhoto()`, `sendStartVideo()`, `sendStopVideo()`, `sendStartAudio()`, `sendStopAudio()`, `sendStartSpeech()`, `sendStopSpeech()`, `sendFindDevice()`, `sendRequestThumbnail()`, `queryBattery()`, `queryDeviceInfo()`, `queryMediaCount()`, `sendSyncTime()` 등.
  - 응답 처리: `0x42` 배터리 → `onBatteryStatus(level, charging)` 콜백, `0x43` → `onDeviceInfo`, `0x41` dataType 4 → `onMediaCount`, `0x59` GPT_UPLOAD 마이크 오디오 프레임 → `onAudioStreamFrame(payloadLength, totalFrames)` 훅(디코더 확장 포인트). `0x73` AI 사진 촬영 완료(`02 00 0C ...`) 이벤트를 받으면 `0xFD` 빈 payload로 썸네일을 자동 요청합니다.
  - **`0xFD` JPEG 썸네일 → 자동 Gemini**: 수신한 `0xFD` payload(5바이트 헤더 + JPEG)를 모아 SOI~EOI JPEG가 완성되면 `cacheDir/glass_photos/glass_<ts>.jpg`에 저장하고 `ApkFileProvider`(`content://com.way2789.aiglass.apkprovider/glass_photo/...`) URI로 `onPhotoReceived(Uri)`를 호출해 v1.5의 자동 Gemini 분석/번역 파이프라인에 그대로 연결합니다.
- **UI 연동 (`activity_main.xml`, `MainActivity`)**:
  - 상단(독 상태 줄) `tvGlassBadge`에 M88 연결 시 배터리 잔량을 표시합니다: `● M88 · 85%` (충전 중이면 `⚡`). 연결 직후 배터리 응답 전에는 `● M88 연결됨`.
  - BLE 탭에 `M88 (HeyCyan) 글래스 제어` 카드를 추가: `M88 AI 사진(즉시 분석)` · `일반 사진` · `녹화 시작/중지` · `녹음 시작/중지` · `기기 찾기(비프)` · `배터리 새로고침` 버튼과 배터리·펌웨어·미디어 개수·채널을 보여주는 `tvM88Status`.
  - `M88 AI 사진(즉시 분석)`으로 요청한 사진은 사진 자동 모드가 꺼져 있어도 썸네일이 도착하면 바로 Gemini 설명 분석으로 전송합니다.
  - BLE 연결 상태 배지는 상태 문구가 아니라 트랜스포트의 실제 연결 상태(`isConnected()`, `isM88Connected()`)를 따르도록 정리했고, `ON_BLE_CONNECT` 루틴은 연결 전환 시 1회만 실행됩니다.
- **테스트**: `HeyCyanProtocolTest` 추가(CRC16 표준 체크값·takePhoto 패킷·빈 payload `FF FF`·syncTime LE32·명령 payload·패킷 왕복/손상/가짜 매직 재동기화·조각 재조립·300B 대용량 패킷·배터리/미디어/펌웨어 파싱·`0x73` 이벤트·`0xFD` JPEG 조립(헤더/분할/SOI 경계/EOI 뒤 쓰레기)·M88 이름 판별).
- **버전**: `versionCode 7`, `versionName 1.6`.

## v1.5 변경사항 — UI 다듬기 & 기능 4종 추가
- **리퀴드 글래스 컴팩트 플로팅 독 (접기/펼치기)** (`res/layout/activity_main.xml`, `MainActivity`):
  - 하단 상주 바를 `bg_glass_dock` 다크 유리 독으로 다듬고, 기본은 **한 줄 컴팩트 독**(`사진` · `음성` · `번역` · `실시간 통역` · 최근 사진 썸네일 · `▼/▲` 접기/펼치기 토글)만 표시해 상주 Gemini 화면을 넓게 확보합니다. 접기/펼침 상태는 `aiglass_prefs`의 `dock_expanded`에 저장됩니다.
  - 위쪽 상태 배지 줄에는 **글래스 연결 상태 배지**(`○ 글래스 미연결` / `● 글래스 연결됨`, BLE 연결 시 강조) · **`● Gemini 상주` 배지** · **활성 모드 칩**(실시간 번역 ON · 음성 대기 ON · 사진 자동 …)을 표시합니다.
  - 펼침 영역: 전체 퀵 독(`앞 설명` · `글자 인식` · `기억` · `BLE` · `루틴`) + 모드 토글(`음성 대기` / `사진 자동` / `응답 읽기` / `실시간 번역`) + 목표 언어 선택 + 가로 스크롤 빠른 질문 칩 + 최근 사진 썸네일 바 + 상태 로그.
  - 드로어블 다듬기: `bg_glass_panel` · `bg_glass_card` · `bg_glass_dock` · `bg_glass_subtitle`(반투명 다크 유리 + 상단 하이라이트), `bg_glass_pill`(상태 배지), `bg_glass_chip`/`bg_glass_chip_accent`(칩), `bg_photo_thumb`(둥근 썸네일 테두리).
- **실시간 연속 번역 모드 (동시통역)** (`MainActivity`, `VoiceCommandHelper`, `core/VoiceCommandRouter`, `GeminiBridge`):
  - 상주 독의 `실시간 통역` 버튼(또는 펼침 영역 `실시간 번역 ON/OFF` 토글)으로 켜고, `목표 언어: 한국어↔영어 / 한국어↔일본어 / 자동→한국어 ▾` 버튼으로 목표 언어를 고릅니다(`aiglass_prefs`에 저장).
  - 켜져 있으면 `SpeechRecognizer`가 부분 인식(`EXTRA_PARTIAL_RESULTS`)을 포함한 연속 청취를 하고, 최종 인식 문장을 번역 전용 프롬프트(`"다음 문장을 자연스러운 [목표언어]로만 짧게 번역해 줘(설명 없이 번역문만): ..."`)로 상주 Gemini에 조용히(토스트/클립보드 덮어쓰기 없이 `sendToInAppGemini(..., announce=false)`) 전송합니다.
  - 앱 상단에 **플로팅 번역 자막 카드**(`cardLiveSubtitle`)를 띄워 원문(`tvLiveSource`)과 번역 결과(`tvLiveTranslation`)를 크게 보여주고, Gemini 응답이 오면 카드에 반영하면서 TTS로 즉시 읽습니다(다시 듣기 / 닫기 버튼 포함). TTS 동안 연속 듣기를 잠시 멈추고 발화 종료 후 자동 재개하며, 응답이 15초 이상 없으면 다시 듣기로 복귀합니다.
  - 한국어↔영어·한국어↔일본어는 들린 말에 한글이 있으면 상대 언어로, 없으면 한국어로 번역합니다(`VoiceCommandRouter.liveTranslateTarget`). 자막용 번역문 정리(마크다운·`번역:` 머리말 제거)는 `VoiceCommandRouter.cleanTranslationResult`.
- **최근 사진 썸네일 프리뷰 & 원터치 재전송** (`MainActivity`, `activity_main.xml`):
  - 최근 촬영/글래스 수신 사진(`latestPhotoUri`, `aiglass_prefs`의 `latest_photo_uri`에 저장)이 있으면 컴팩트 독 옆에 작은 둥근 썸네일(`ivDockThumb`)을, 펼침 영역에 `이 사진으로 질문 ▸` 바(`llPhotoThumbBar`)를 표시합니다.
  - 썸네일을 탭하면 큰 미리보기 다이얼로그(`다시 찍기` / `앞 설명` / `번역` / `글자 인식` / `닫기`)가 열려 바로 재전송할 수 있습니다.
- **자주 쓰는 빠른 질문 칩** (`QuickPromptStore`, `core/QuickPromptLogic`, `HorizontalScrollView`):
  - 기본 칩 4종(`영어로 말해줘`, `핵심만 3줄 요약`, `이거 얼마야?`, `일본어로 번역`)이 최초 1회 `filesDir/quick_prompts.json`에 시드됩니다. 탭하면 상주 Gemini에 즉시 전송되고, `attachPhoto`가 켜진 칩은 최근 사진이 있으면 자동으로 함께 첨부합니다.
  - `+ 추가` 칩으로 제목/프롬프트/사진 첨부 여부를 입력해 최대 24개까지 추가하고, 칩을 길게 누르면 삭제합니다.
- **기억 검색 & 내보내기** (`MemoryStore`, `core/MemoryLogic`, `activity_main.xml`, `MainActivity`):
  - 기억 탭 상단의 검색 입력창(`etMemorySearch`)으로 내용·날짜·시각을 실시간 필터링합니다(공백 구분 다중 토큰 AND, 예: `12-21 우유`, `2026-12-21`, `14:30`). 상단에 `표시 N / 전체 M개` 카운트를 표시합니다.
  - `내보내기 (공유·복사·저장)` 버튼: 현재 목록(검색 중이면 검색 결과)을 날짜별 마크다운으로 정리해 `공유 시트로 보내기`(`Intent.ACTION_SEND` + `ApkFileProvider`의 `export` 경로 `cacheDir/exports/memories.txt`) / `클립보드에 복사` / `파일로 저장`(`getExternalFilesDir/exports/memories_YYYYMMDD_HHmmss.md`) 중 선택할 수 있습니다.
- **테스트**: `QuickPromptLogicTest`, `MemoryLogicTest`, `LiveTranslateLogicTest` 추가(`bash test/run_tests.sh` 전체 통과).
- **버전**: `versionCode 6`, `versionName 1.5`.

## v1.4 변경사항 — 루틴(자동 실행) 기능
- **루틴 저장소 (`RoutineStore` + `core/RoutineLogic`)**: `filesDir/routines.json`에 루틴을 저장합니다. 각 루틴은 `id`, `title`, `triggerType`(`TIME` | `ON_BLE_CONNECT` | `ON_APP_START` | `MANUAL`), `hour`/`minute`, `actionType`(`GEMINI_PROMPT` | `MEMORY_SUMMARY` | `MODE_PRESET` | `TTS_SAY`), `actionPayload`, `enabled`, `lastRunDate`를 가집니다. 최초 1회 아래 샘플 3종이 자동 시드됩니다(설치 직후 이미 지난 시각의 TIME 루틴은 오늘 실행된 것으로 표시해 내일부터 정상 실행).
  1. `아침 브리핑` — 매일 07:30 · `GEMINI_PROMPT` · "오늘 날씨랑 중요한 일 짧게 브리핑해 줘"
  2. `글래스 연결 시 자동 번역+음성대기` — `ON_BLE_CONNECT` · `MODE_PRESET` · `VOICE_ON|PHOTO_TRANSLATE`
  3. `오늘 기억 요약` — 매일 22:00 · `MEMORY_SUMMARY`
- **루틴 탭 UI**: 하단 탭 바의 `루틴`(및 상주 퀵 독의 `루틴`) 버튼으로 여는 리퀴드 글래스 오버레이 `tabRoutine`. 루틴 이름 · 트리거 스피너(매일 지정 시각 / 글래스 연결 시 / 앱 시작 시 / 수동 실행) · 시각 버튼(`TimePickerDialog`, `HH:MM`) · 동작 스피너(Gemini 질문/실행 / 오늘 기억 읽어주기 / 음성대기·사진모드 켜기 / TTS 안내) · 실행 내용 · `루틴 추가` 버튼으로 등록하고, 목록(`lvRoutines`)에서 **탭 = 즉시 실행**, **길게 누르기 = 켜기/끄기 · 삭제** 다이얼로그를 엽니다.
- **자동 실행 엔진 (`MainActivity` + `RoutineScheduler` + `RoutineReceiver`)**:
  - `TIME`: `AlarmManager`(가능하면 `setExactAndAllowWhileIdle`, 권한이 없으면 `setAndAllowWhileIdle`) 1회성 알람을 다음 예약 시각에 맞춰 등록하고, 앱이 포그라운드일 때는 1분 주기 `Handler` 체크가 정시에 바로 실행합니다. 앱을 꺼 둔 사이 지난 미실행 `TIME` 루틴은 다음 앱 실행 직후 따라 실행됩니다. 같은 날(`YYYY-MM-DD`) 이미 실행된 `TIME` 루틴은 `lastRunDate`로 중복 실행을 막습니다.
  - `ON_APP_START`: 앱 시작 직후 활성 루틴 자동 실행. `ON_BLE_CONNECT`: BLE 글래스 연결 성공(`onConnectionState` "연결됨") 시 활성 루틴 자동 실행.
  - 앱이 꺼져 있을 때 알람이 울리면 `RoutineReceiver`가 알림(채널 `aiglass_routines`)을 띄우고, 알림을 누르면 해당 루틴이 실행됩니다. 부팅/앱 업데이트 후에는 알람을 자동 재등록합니다.
  - `MODE_PRESET`는 `VOICE_ON|PHOTO_TRANSLATE` 같은 파이프(`|`) 구분 모드값을 해석해 상주 바의 `음성 대기` / `사진 자동` / `응답 읽기` 토글에 적용합니다.
- **음성 명령 연동 (`VoiceCommandRouter` / `VoiceCommandHelper`)**: `"루틴 <이름> 실행"`, `"루틴 <이름>"`, `"<루틴이름> 실행"` 발화를 `ROUTINE` 명령으로 분류해 제목이 일치하는 활성 루틴을 즉시 실행합니다. 일치하는 루틴이 없으면 기존처럼 상주 Gemini로 발화를 그대로 전달하므로 `REMEMBER` / `TRANSLATE` / `DESCRIBE` / `RECOGNIZE` / `GENERAL_GEMINI` 분류에는 영향이 없습니다.
- **권한**: `POST_NOTIFICATIONS`(Android 13+), `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM`를 매니페스트에 추가했습니다.
- **버전**: `versionCode 5`, `versionName 1.4`.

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
1. **Apple iOS 다크 모드 3단 불투명 UI (v1.8)**
   - **Gemini(상주 기본 화면)**: 앱 내 `WebView` (`https://gemini.google.com/app`, 구글 계정 로그인 유지, `onShowFileChooser` 사진 첨부, 외부 앱 스킴 차단, 응답 자동 TTS)
   - **홈**: 캡처 미리보기, 사진 촬영·동영상 녹화·음성 녹음(AAC `.m4a`), 핸즈프리 음성 명령(`SpeechRecognizer` + `TTS`), 인앱 Gemini 즉시 분석 버튼
   - **기억**: 온디바이스 `MemoryStore` (`memories.json`) — 메모/음성 기억 저장, 내용·날짜·시각 실시간 검색(`core/MemoryLogic`), 탭 시 TTS 읽어주기, 길게 눌러 삭제, 마크다운 내보내기(공유·복사·파일 저장)
   - **BLE(v1.6)**: `BleGlassesTransport` + `core/HeyCyanProtocol` — M88(HeyCyan) 0xBC/CRC16 프로토콜 채널(de5bf728 우선, 6e40fff0/7905fff0 폴백) 자동 선택, SYNC_TIME/BATTERY/DEVICE_INFO/MEDIA_COUNT 핸드셰이크 + 15초 HEARTBEAT, AI 사진(0xFD 썸네일 → 자동 Gemini 분석) · 일반 사진 · 녹화 · 녹음 · 기기 찾기 · 배터리 새로고침, 배터리 잔량 배지, GATT UUID 전체 덤프 및 복사, CCCD `0x2902` Notify/Indicate 구독, `writeCommand` 패킷 전송, 기존 AGPH 이미지 패킷 수신 훅(`onPhotoReceived`), `BluetoothAudioRouter` HFP/BLE 통화 오디오 라우팅
   - **루틴(v1.4)**: `RoutineStore` + `core/RoutineLogic` — 매일 지정 시각 · 글래스 연결 시 · 앱 시작 시 · 수동 실행 트리거와 Gemini 질문 / 기억 요약 / 모드 프리셋 / TTS 안내 동작을 조합한 루틴 등록·목록·즉시 실행·켜기/끄기·삭제, `AlarmManager` + 포그라운드 1분 체크 + 알림 폴백
   - **3단 불투명 셸(v1.5 → v1.8)**: ① 상단 바(`M88 배지` · `[Web | API]` 세그먼트 · `v1.8 · 업데이트` · `⚙ 설정` + 상태 배지) ② 중앙 본문(선택된 탭 1개만 표시) ③ 자막 카드 + 컴팩트/확장 독(📷 사진 · 질문 입력 · ➤ · 🎤 · ▼/▲ 펼치기 + 펼침 영역: 전체 퀵 독 · `음성 대기` / `사진 자동` / `응답 읽기` / `실시간 번역` 토글 · 목표 언어 · 빠른 질문 칩 · 최근 사진 재전송) + 하단 탭 바
2. **Gemini 연동 — WebView 모드 · REST API 모드 (v1.7)**
   - **WebView 모드**: 상주 Gemini WebView에 프롬프트 자동 입력 + 사진 자동 첨부 + 전송 (외부 Gemini 앱/브라우저로 나가지 않음). UA 정리·쿠키 유지·`로그인 필요 → 바로 로그인` 배지·데스크톱 UA 모드로 랜딩 페이지 문제 해결
   - **API 모드**: ⚙ 설정에서 API 키(AndroidKeyStore 암호화)·모델·시스템 프롬프트를 저장하면 `generativelanguage.googleapis.com` REST API로 텍스트/사진(리사이즈 JPEG Base64)을 초고속 처리. 응답 시간 배지 · 채팅 버블 · 자막 카드 · TTS 연동. 프롬프트는 WebView 모드에서 클립보드에도 복사
   - `[Web | API]` 세그먼트로 언제든 전환(WebView는 `GONE`으로만 숨기고 destroy하지 않아 세션 유지)
3. **BLE 글래스 사진 패킷 프레이밍(v1.3 예약)**
   - `AGPH` + `0x01`(START, 4바이트 big-endian 전체 크기) / `0x02`(DATA 청크) / `0x03`(END), 또는 JPEG SOI(`FF D8 FF`) 단일 패킷
   - 조립된 사진은 `cacheDir/glass_photos/glass_<ts>.jpg`로 저장 후 `content://com.way2789.aiglass.apkprovider/glass_photo/<name>` URI로 `onPhotoReceived(Uri)`에 전달

## 빌드 방법 (Gradle 없음)
```bash
cd work/ai-glass-companion
bash test/run_tests.sh       # 순수 Java 코어 테스트 (GeminiApiJson, GeminiWebPolicy, VoiceCommandRouter, PhotoAutoPolicy, ResponseTextPolicy, RoutineLogic, QuickPromptLogic, MemoryLogic, LiveTranslateLogic, HeyCyanProtocol)
bash build.sh                 # dist/AIGlassCompanion.apk 생성 및 서명 + downloads/AIGlassCompanion.apk 복사
```
- 툴체인: `/workspace/.local/apkbuild` (JDK 17, Android SDK 34, `aapt2` / `javac` / `d8` / `zipalign` / `apksigner`)
- `test/support/org/json`은 호스트 JVM 테스트용 `org.json` 최소 셰임입니다(앱 APK에는 패키징되지 않고 Android 내장 `org.json`을 사용).
- `private/signing.keystore`는 `.gitignore`로 제외됩니다.
