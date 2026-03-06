# Tasks: Gemini Sibling

## 작업 목록

### Phase 1: MVP-1 (엔진 상주 + 콘솔)

| ID | 작업 | 상태 | 비고 |
|----|------|------|------|
| T001 | Android 프로젝트 구조 생성 | ✅ 완료 | |
| T002 | Assets Unpacker 유틸 구현 | ✅ 완료 | |
| T003 | Process Watchdog 구현 (exponential backoff) | ✅ 완료 | |
| T004 | ForegroundService (EngineService) 구현 | ✅ 완료 | |
| T005 | ConsoleActivity UI 구현 | ✅ 완료 | |
| T006 | EngineClient (OkHttp SSE 스트리밍) 구현 | ✅ 완료 | |
| T007 | SimulatedEngineServer (테스트용) 구현 | ✅ 완료 | |
| T008 | SettingsActivity 구현 | ✅ 완료 | |
| T009 | API 25 호환성 문제 수정 | ✅ 완료 | foregroundServiceType 제거 완료 |

### Phase 2: MVP-2 (파일 생성 워크스페이스)

| ID | 작업 | 상태 | 비고 |
|----|------|------|------|
| T010 | Node engine.js 구현 | ✅ 완료 | |
| T011 | Workspace 디렉토리 관리 | ✅ 완료 | engine.js에 포함 |
| T012 | Gemini CLI 연동 | ✅ 완료 | placeholder 포함 |

### Phase 3: MVP-3 (APK Forge)

| ID | 작업 | 상태 | 비고 |
|----|------|------|------|
| T013 | APK Forge (build_apk.js) 구현 | ✅ 완료 | |
| T014 | 템플릿 앱 스캐폴딩 생성 | ✅ 완료 | codegen 모드에서 생성 |
| T015 | Keystore 생성/관리 | ✅ 완료 | build_apk.js에 포함 |
| T016 | BuildActivity 연동 완성 | ✅ 완료 | |
| T017 | PackageInstaller 설치 플로우 | ✅ 완료 | |

### Phase 4: Tool 앱 생태계

| ID | 작업 | 상태 | 비고 |
|----|------|------|------|
| T018 | BootReceiver 구현 | ✅ 완료 | |
| T019 | CommandReceiver 구현 | ✅ 완료 | |
| T020 | 외부 앱 통신 인터페이스 | ✅ 완료 | Intent 기반 |

### Phase 5: 바이너리 배치

| ID | 작업 | 상태 | 비고 |
|----|------|------|------|
| T021 | 바이너리 설치 스크립트 작성 | ✅ 완료 | setup_binaries.sh |
| T022 | Node.js ARM64 바이너리 배치 | ✅ 완료 | Termux nodejs 패키지에서 추출 |
| T023 | SDK 도구 복사 (aapt2, d8, zipalign, apksigner) | ✅ 완료 | Android SDK에서 자동 복사 |
| T024 | android.jar (API 25) 배치 | ✅ 완료 | |

### Phase 6: Gemini API 연동

| ID | 작업 | 상태 | 비고 |
|----|------|------|------|
| T025 | @google/generative-ai SDK 설치 | ✅ 완료 | npm install 완료 |
| T026 | engine.js에 Gemini API 연동 | ✅ 완료 | 스트리밍 응답 지원 |
| T027 | 설정 화면에 API 키 입력 UI 추가 | ✅ 완료 | SettingsActivity 수정 |
| T028 | EngineService에서 API 키 환경변수 전달 | ✅ 완료 | GEMINI_API_KEY |

---

## ✅ 모든 작업 완료!

### 바이너리 설치 현황

| 항목 | 경로 | 크기 | 상태 |
|------|------|------|------|
| Node.js ARM64 | `assets/runtime/node/arm64-v8a/bin/node` | 44MB | ✅ |
| aapt2 | `assets/toolchain/bin/aapt2` | 9.8MB | ✅ |
| d8 | `assets/toolchain/bin/d8` | 2.6KB | ✅ |
| d8.jar | `assets/toolchain/lib/d8.jar` | 14MB | ✅ |
| zipalign | `assets/toolchain/bin/zipalign` | 546KB | ✅ |
| apksigner | `assets/toolchain/bin/apksigner` | 2.9KB | ✅ |
| apksigner.jar | `assets/toolchain/lib/apksigner.jar` | 1.0MB | ✅ |
| android.jar | `assets/toolchain/framework/android.jar` | 33MB | ✅ |

---

## 완료된 작업 히스토리

- 2026-02-09 #1: T001~T008, T016, T017 완료 (Phase 1 대부분)
- 2026-02-09 #2: T009 API 25 호환성 수정, T010~T015, T018~T020 완료
- 2026-02-09 #3: T021~T024 바이너리 설치 완료
- 2026-02-09 #4: T025~T028 Gemini API 연동 완료
