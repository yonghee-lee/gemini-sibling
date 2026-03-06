# Implementation Plan: Gemini Sibling

## 계획 작성일: 2026-02-09 #1

---

## 1. 목표

Android 7.1.1 (API 25) 기기에서 동작하는 "상주 앱(Resident App)"을 개발한다.

### 핵심 기능:
1. **Foreground Service로 Node.js 런타임 상주 실행**
   - 내부에 Node.js + Gemini CLI 포함
   - 백그라운드에서 지속적으로 실행

2. **명령 실행 및 스트리밍 결과 반환**
   - 127.0.0.1:8765 로컬 HTTP 서버 통신
   - SSE(Server-Sent Events) 기반 실시간 스트리밍

3. **온디바이스 APK Forge (Gradle 없는 빌드)**
   - aapt2, javac, d8, zipalign, apksigner 파이프라인
   - 템플릿 기반 APK 생성

4. **PackageInstaller를 통한 사용자 승인 기반 설치**

---

## 2. 기능 목록

| 기능 | 설명 | 우선순위 | 상태 |
|------|------|----------|------|
| ForegroundService | Node 엔진 프로세스 상주 실행/감시/재시작 | P0 | ✅ 구현됨 |
| Assets Unpacker | assets에서 runtime/toolchain 추출 + chmod | P0 | ✅ 구현됨 |
| Process Watchdog | 프로세스 죽으면 exponential backoff로 재시작 | P0 | ✅ 구현됨 |
| ConsoleActivity | 명령 입력 + 실시간 로그 스트리밍 UI | P0 | ✅ 구현됨 |
| EngineClient | OkHttp SSE 스트리밍 클라이언트 | P0 | ✅ 구현됨 |
| Node engine.js | 로컬 HTTP 서버 + Gemini CLI 연동 | P1 | 🔄 진행중 |
| SimulatedEngine | Node 없을 때 테스트용 시뮬레이터 | P1 | ✅ 구현됨 |
| APK Forge | Gradle 없는 빌드 파이프라인 (build_apk.js) | P1 | ⏳ 예정 |
| PackageInstaller | APK 설치 승인 UI 연동 | P0 | ✅ 구현됨 |
| 템플릿 앱 스캐폴딩 | 기본 앱 템플릿 구조 | P2 | ⏳ 예정 |
| Boot Receiver | 부팅 시 자동 시작 | P2 | ⏳ 예정 |
| Settings | 설정 화면 (YOLO 모드, 포트 등) | P1 | ✅ 구현됨 |

---

## 3. 코드 구조

```
gemini-sibling/
├── app/
│   ├── build.gradle.kts          # 앱 빌드 설정 (minSdk 25)
│   └── src/main/
│       ├── AndroidManifest.xml   # 권한 및 컴포넌트 선언
│       ├── java/com/gemini/sibling/
│       │   ├── GeminiSiblingApp.kt      # Application 클래스
│       │   ├── service/
│       │   │   ├── EngineService.kt     # Foreground Service
│       │   │   └── SimulatedEngineServer.kt  # 테스트용 서버
│       │   ├── network/
│       │   │   └── EngineClient.kt      # OkHttp SSE 클라이언트
│       │   ├── ui/
│       │   │   ├── ConsoleActivity.kt   # 메인 콘솔 UI
│       │   │   ├── SettingsActivity.kt  # 설정 화면
│       │   │   └── BuildActivity.kt     # 빌드 진행 UI
│       │   ├── util/
│       │   │   ├── AssetsUnpacker.kt    # Asset 추출 유틸
│       │   │   └── ProcessWatchdog.kt   # 프로세스 감시
│       │   └── receiver/
│       │       ├── BootReceiver.kt      # 부팅 시 자동시작
│       │       └── CommandReceiver.kt   # 외부 앱 명령 수신
│       ├── res/                   # 리소스 파일들
│       └── assets/                # 런타임 바이너리 (placeholder)
│           ├── runtime/
│           │   ├── node/<abi>/bin/node
│           │   └── engine/engine.js
│           └── toolchain/
│               ├── aapt2/<abi>/aapt2
│               ├── d8/d8.jar
│               ├── android-25/android.jar
│               └── ...
├── build.gradle.kts              # 루트 빌드 설정
├── settings.gradle.kts           # 프로젝트 설정
└── gradle/                       # Gradle wrapper
```

---

## 4. 주요 아키텍처 결정

### 4.1 기술 스택

| 항목 | 선택 | 이유 |
|------|------|------|
| 언어 | Kotlin | 현대적, 간결, AndroidX 호환 |
| minSdk | 25 (Android 7.1.1) | 요구사항 |
| targetSdk | 25 | 최대 호환성 (최신 API 제약 회피) |
| 빌드 도구 | Gradle 8.2 + AGP 8.2.0 | 안정적인 버전 |
| HTTP 클라이언트 | OkHttp 4.9.3 | SSE 스트리밍 지원, API 25 호환 |
| 비동기 처리 | Kotlin Coroutines | 간결한 비동기 코드 |
| UI | View Binding | API 25 호환, 간단함 |

### 4.2 Android 7.1.1 (API 25) 호환성 고려사항

⚠️ **중요**: 다음 사항들을 반드시 준수해야 합니다:

1. **Notification Channel**
   - API 26+ 에서만 필요
   - 버전 체크 후 조건부 생성 ✅

2. **Foreground Service**
   - API 26+: `startForegroundService()` 필요
   - API 25: `startService()` 사용 ✅
   - `foregroundServiceType` 속성 제거 필요 ⚠️

3. **FileProvider**
   - API 24+ 에서 파일 URI 공유 시 필요 ✅

4. **Runtime Permissions**
   - API 23+ 에서 위험 권한 런타임 요청
   - 현재 사용 권한은 일반 권한이라 문제 없음 ✅

5. **AndroidX 라이브러리 버전**
   - API 25 지원하는 버전 사용 필요 ✅

### 4.3 IPC 전략

```
┌─────────────────┐     localhost:8765      ┌─────────────────┐
│  ConsoleActivity│ ◄──────────────────────►│  Node Engine    │
│  (UI Layer)     │        HTTP/SSE         │  (engine.js)    │
└─────────────────┘                         └─────────────────┘
         │                                           │
         │ Bind                                      │ Child Process
         ▼                                           ▼
┌─────────────────┐                         ┌─────────────────┐
│  EngineService  │                         │  Gemini CLI     │
│  (Foreground)   │                         │                 │
└─────────────────┘                         └─────────────────┘
```

### 4.4 빌드 파이프라인 (APK Forge)

```
[Source Code] 
     │
     ▼
[aapt2 compile] ──► res.zip
     │
     ▼
[aapt2 link] ──► app-unsigned.apk + R.java
     │
     ▼
[javac] ──► .class files
     │
     ▼
[d8] ──► classes.dex
     │
     ▼
[zip] ──► classes.dex → app-unsigned.apk
     │
     ▼
[zipalign] ──► app-aligned.apk
     │
     ▼
[apksigner] ──► app-signed.apk
     │
     ▼
[PackageInstaller] ──► 설치
```

---

## 5. 발견된 문제점 및 수정 필요 사항

### ⚠️ API 25 호환성 문제

| 파일 | 문제 | 해결 방법 |
|------|------|----------|
| AndroidManifest.xml | `foregroundServiceType="dataSync"` (API 29+) | 속성 제거 |
| EngineService.kt | `startForegroundService()` 호출 위치 | API 레벨 체크 추가 |

---

## 6. 다음 단계

1. **API 25 호환성 문제 수정** (즉시)
2. **Node engine.js 구현** (Phase 1 완료)
3. **APK Forge (build_apk.js) 구현** (Phase 3)
4. **템플릿 앱 구조 생성** (Phase 3)
5. **BootReceiver/CommandReceiver 구현** (Phase 4)

---
