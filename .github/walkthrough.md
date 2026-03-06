# Walkthrough: Gemini Sibling 구현

## 작성일: 2026-02-09

---

## 1. 작업 개요

Android 7.1.1 (API 25)에서 동작하는 "Gemini Sibling" 앱의 Phase 1~3 핵심 구현을 완료했습니다.

**완료된 주요 기능:**
- Foreground Service 기반 Node.js 엔진 상주 실행
- OkHttp SSE 스트리밍 기반 실시간 명령 실행
- Gradle 없는 온디바이스 APK 빌드 파이프라인 (APK Forge)
- PackageInstaller 연동 설치 플로우

---

## 2. 세부 단계

### 2.1 프로젝트 구조 생성

1. **Gradle 설정 파일 생성**
   - `settings.gradle.kts`: 프로젝트 이름 및 모듈 설정
   - `build.gradle.kts`: AGP 8.2.0 + Kotlin 1.9.20
   - `app/build.gradle.kts`: minSdk=25, targetSdk=25

2. **AndroidManifest.xml 작성**
   - 권한: INTERNET, FOREGROUND_SERVICE, RECEIVE_BOOT_COMPLETED, REQUEST_INSTALL_PACKAGES, WAKE_LOCK
   - 컴포넌트: Activity 3개, Service 1개, Receiver 2개, FileProvider

### 2.2 핵심 컴포넌트 구현

1. **GeminiSiblingApp.kt**
   - Application 클래스
   - Notification Channel 생성 (API 26+ 조건부)
   - 설정 관리 (SharedPreferences)

2. **EngineService.kt**
   - Foreground Service로 Node 엔진 관리
   - 상태 콜백 시스템
   - assets unpack + 실행 권한 설정
   - SimulatedEngineServer 폴백 지원

3. **ProcessWatchdog.kt**
   - 프로세스 생명주기 관리
   - Exponential backoff 재시작 (1초 → 최대 60초)
   - stdout/stderr 스트리밍

4. **AssetsUnpacker.kt**
   - assets에서 filesDir로 파일 추출
   - 버전 관리로 중복 추출 방지
   - 바이너리 파일 실행 권한 자동 설정

5. **EngineClient.kt**
   - OkHttp 기반 HTTP 클라이언트
   - SSE (Server-Sent Events) 스트리밍 지원
   - 모드별 요청: chat, codegen, build

### 2.3 UI 구현

1. **ConsoleActivity.kt**
   - 실시간 로그 스트리밍 콘솔
   - 색상 구분 (stdout: 청록, stderr: 빨강, system: 회색)
   - 명령어 파싱 (/codegen, /build, help 등)

2. **SettingsActivity.kt**
   - 자동 시작 설정
   - YOLO 모드 토글
   - 엔진 포트 설정

3. **BuildActivity.kt**
   - APK 빌드 진행률 표시
   - 빌드 로그 스트리밍
   - 설치 다이얼로그 및 런치 옵션

### 2.4 Node.js 엔진 구현

1. **engine.js**
   - HTTP 서버 (127.0.0.1:8765)
   - SSE 기반 응답 스트리밍
   - 엔드포인트: /health, /status, /run, /workspace

2. **build_apk.js (APK Forge)**
   - 7단계 빌드 파이프라인:
     1. aapt2 compile (리소스 컴파일)
     2. aapt2 link (리소스 링크 + R.java 생성)
     3. javac (Java 컴파일)
     4. d8 (DEX 생성)
     5. zip (DEX → APK 추가)
     6. zipalign (APK 정렬)
     7. apksigner (APK 서명)
   - 디버그 키스토어 자동 생성

---

## 3. 문제 및 해결책

### 문제 1: API 25 호환성 - foregroundServiceType

**문제:**
```xml
android:foregroundServiceType="dataSync"
```
이 속성은 API 29 (Android 10) 이상에서만 사용 가능합니다.

**해결:**
```xml
<!-- 속성 제거 -->
<service
    android:name=".service.EngineService"
    android:enabled="true"
    android:exported="false" />
```

### 문제 2: FOREGROUND_SERVICE 권한

**문제:**
`FOREGROUND_SERVICE` 권한은 API 28 (Android 9) 이상에서만 필요합니다.

**해결:**
선언은 유지하되 (하위 호환), 실제 동작에는 영향 없음:
```xml
<!-- API 28+에서만 필요하지만, 선언해도 하위 버전에서 무시됨 -->
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
```

### 문제 3: Notification Channel

**문제:**
Notification Channel은 API 26 (Android 8) 이상에서만 필요합니다.

**해결:**
조건부 생성:
```kotlin
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    val channel = NotificationChannel(...)
    notificationManager.createNotificationChannel(channel)
}
```

### 문제 4: startForegroundService()

**문제:**
`startForegroundService()`는 API 26 이상 메서드입니다.

**해결:**
조건부 호출:
```kotlin
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    context.startForegroundService(intent)
} else {
    context.startService(intent)
}
```

---

## 4. 결과 및 다음 단계

### 완료된 산출물

| 카테고리 | 파일 수 | 상태 |
|----------|---------|------|
| Kotlin 소스 | 10개 | ✅ |
| XML 리소스 | 15개+ | ✅ |
| JavaScript (Node) | 3개 | ✅ |
| Gradle 설정 | 4개 | ✅ |

### 남은 작업

1. ~~**바이너리 배치 (수동)**~~ ✅ 완료 (2026-02-09 #2 참조)
   - ~~Node.js ARM 바이너리~~
   - ~~Android SDK 도구 (aapt2, d8, zipalign, apksigner)~~
   - ~~android.jar (API 25)~~

2. **테스트**
   - 실제 Android 7.1.1 기기에서 테스트
   - APK 빌드 파이프라인 검증

3. **개선 사항**
   - Gemini CLI 실제 연동
   - 에러 핸들링 강화
   - UI/UX 개선

### 빌드 및 실행

```bash
# 프로젝트 디렉토리에서
./gradlew assembleDebug

# APK 위치
app/build/outputs/apk/debug/app-debug.apk

# 설치
adb install app/build/outputs/apk/debug/app-debug.apk
```

---

## 추가 작성일: 2026-02-09 #2

---

## 1. 작업 개요

Node.js ARM64 바이너리 및 Android SDK 도구들을 자동으로 배치하는 스크립트를 작성하고 실행하여 모든 의존성 바이너리를 설치 완료했습니다.

---

## 2. 세부 단계

### 2.1 바이너리 설치 스크립트 작성

1. **setup_binaries.sh** - 메인 설치 스크립트
   - Android SDK 경로 자동 감지 (`ANDROID_HOME`, `ANDROID_SDK_ROOT`, 기본 경로)
   - 디렉토리 구조 자동 생성
   - SDK 도구 자동 복사 (aapt2, d8, zipalign, apksigner, android.jar)
   - 설치 상태 검증

2. **download_node_binary.sh** - Node.js 다운로드 스크립트
   - 여러 소스에서 다운로드 시도 (prebuilt, Termux 패키지, NodeJS Mobile)
   - 자동 폴백 메커니즘

3. **install_node_now.sh** - 직접 설치 스크립트
   - Termux nodejs 패키지에서 직접 추출
   - 가장 안정적인 방법

### 2.2 Node.js 바이너리 획득

Termux 공식 패키지 미러에서 nodejs 패키지를 다운로드하고 추출:

```bash
# Termux nodejs 패키지 다운로드
curl -fsSL -o nodejs.deb "https://packages.termux.dev/apt/termux-main/pool/main/n/nodejs/nodejs_25.3.0-1_aarch64.deb"

# bsdtar로 deb 파일 추출 (macOS)
bsdtar -xf nodejs.deb
tar -xJf data.tar.xz

# Node 바이너리 복사
cp ./data/data/com.termux/files/usr/bin/node assets/runtime/node/arm64-v8a/bin/node
```

### 2.3 SDK 도구 복사

Android SDK build-tools에서 필요한 도구들을 자동으로 복사:

| 소스 | 대상 |
|------|------|
| `$ANDROID_SDK/build-tools/34.0.0/aapt2` | `assets/toolchain/bin/aapt2` |
| `$ANDROID_SDK/build-tools/34.0.0/d8` | `assets/toolchain/bin/d8` |
| `$ANDROID_SDK/build-tools/34.0.0/lib/d8.jar` | `assets/toolchain/lib/d8.jar` |
| `$ANDROID_SDK/build-tools/34.0.0/zipalign` | `assets/toolchain/bin/zipalign` |
| `$ANDROID_SDK/build-tools/34.0.0/apksigner` | `assets/toolchain/bin/apksigner` |
| `$ANDROID_SDK/build-tools/34.0.0/lib/apksigner.jar` | `assets/toolchain/lib/apksigner.jar` |
| `$ANDROID_SDK/platforms/android-25/android.jar` | `assets/toolchain/framework/android.jar` |

---

## 3. 문제 및 해결책

### 문제 1: macOS의 ar 명령어 호환성

**문제:**
macOS의 기본 `ar` 명령어가 deb 파일 추출에 실패

**해결:**
`bsdtar`를 사용하여 deb 파일 추출:
```bash
bsdtar -xf nodejs.deb
```

### 문제 2: 사전 빌드된 Node.js 바이너리 없음

**문제:**
GitHub의 prebuilt 바이너리 URL들이 더 이상 유효하지 않음

**해결:**
Termux 공식 패키지 미러에서 직접 다운로드:
```
https://packages.termux.dev/apt/termux-main/pool/main/n/nodejs/nodejs_25.3.0-1_aarch64.deb
```

---

## 4. 결과 및 다음 단계

### 최종 바이너리 설치 현황

| 바이너리 | 크기 | 상태 |
|----------|------|------|
| Node.js ARM64 | 44MB | ✅ 설치됨 |
| aapt2 | 9.8MB | ✅ 설치됨 |
| d8.jar | 14MB | ✅ 설치됨 |
| zipalign | 546KB | ✅ 설치됨 |
| apksigner.jar | 1.0MB | ✅ 설치됨 |
| android.jar | 33MB | ✅ 설치됨 |

### 다음 단계

1. ~~**앱 빌드**: `./gradlew assembleDebug`~~ ✅
2. **기기 테스트**: Android 7.1.1 기기에서 설치 및 테스트
3. **Node 엔진 실행 확인**: Foreground Service가 Node를 정상적으로 실행하는지 확인
4. **APK Forge 테스트**: 온디바이스 APK 빌드 파이프라인 검증

---

## 추가 작성일: 2026-02-09 #3

---

## 1. 작업 개요

Google Gemini API를 앱에 통합하여 실제 AI 기능을 사용할 수 있도록 구현했습니다.

---

## 2. 세부 단계

### 2.1 Gemini SDK 설치

```bash
cd app/src/main/assets/runtime
npm init -y
npm install @google/generative-ai
mv node_modules engine/
```

### 2.2 engine.js 수정

Gemini SDK를 사용하여 실제 API 호출을 구현:

```javascript
// SDK 로드
let GoogleGenerativeAI;
try {
    GoogleGenerativeAI = require('@google/generative-ai').GoogleGenerativeAI;
} catch (e) {
    console.warn('[WARN] @google/generative-ai not found, using mock mode');
}

// 초기화
if (GoogleGenerativeAI && GEMINI_API_KEY) {
    const genAI = new GoogleGenerativeAI(GEMINI_API_KEY);
    geminiModel = genAI.getGenerativeModel({ model: 'gemini-1.5-flash' });
}

// 스트리밍 응답
const result = await geminiModel.generateContentStream(systemPrompt);
for await (const chunk of result.stream) {
    const text = chunk.text();
    if (text) {
        sendSSE(res, 'stdout', text);
    }
}
```

### 2.3 설정 UI 추가

`activity_settings.xml`에 API 키 입력 필드 추가:
- 비밀번호 타입 입력 필드
- Google AI Studio 링크 제공
- SharedPreferences에 저장

### 2.4 환경변수 전달

`EngineService.kt`에서 API 키를 환경변수로 전달:

```kotlin
val apiKey = app.getAppPrefs().getString(GeminiSiblingApp.PREF_GEMINI_API_KEY, "") ?: ""
if (apiKey.isNotEmpty()) {
    env["GEMINI_API_KEY"] = apiKey
}
```

---

## 3. Gemini API 사용 방법

### 3.1 API 키 발급

1. https://makersuite.google.com/app/apikey 방문
2. Google 계정으로 로그인
3. "Create API Key" 클릭
4. 발급된 키 복사

### 3.2 앱에서 설정

1. Gemini Sibling 앱 실행
2. 설정 (⚙️) 버튼 클릭
3. "Gemini API Key" 필드에 키 입력
4. 엔진 재시작

---

## 4. 결과

### 수정된 파일들

| 파일 | 변경 내용 |
|------|----------|
| `engine/engine.js` | Gemini SDK 연동, 스트리밍 응답 |
| `activity_settings.xml` | API 키 입력 UI |
| `SettingsActivity.kt` | API 키 저장/로드 |
| `GeminiSiblingApp.kt` | PREF_GEMINI_API_KEY 상수 |
| `EngineService.kt` | 환경변수 경로 수정, API 키 전달 |

### 다음 단계

1. **앱 빌드 및 테스트**
2. **Gemini API 호출 테스트**
3. **코드 생성 기능 고도화**

---
