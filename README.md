# Gemini Sibling

Android 7.1.1 (API 25)에서 동작하는 Gemini 엔진 상주 앱입니다.

## 기능

- **Foreground Service**: Node.js 엔진을 백그라운드에서 상주 실행
- **Console UI**: 명령 입력 및 실시간 스트리밍 출력
- **APK Forge**: Gradle 없이 온디바이스 APK 빌드
- **PackageInstaller 연동**: 빌드된 APK 설치

## 요구사항

- Android 7.1.1 (API 25) 이상
- ARM64 또는 ARM32 기기

## 빌드 방법

```bash
# Gradle wrapper 생성 (필요시)
gradle wrapper

# 빌드
./gradlew assembleDebug

# APK 위치
# app/build/outputs/apk/debug/app-debug.apk
```

## 프로젝트 구조

```
gemini-sibling/
├── app/
│   ├── src/main/
│   │   ├── java/com/gemini/sibling/
│   │   │   ├── GeminiSiblingApp.kt      # Application
│   │   │   ├── service/                  # Foreground Service
│   │   │   ├── ui/                       # Activities
│   │   │   ├── network/                  # HTTP Client
│   │   │   ├── util/                     # Utilities
│   │   │   └── receiver/                 # Broadcast Receivers
│   │   ├── res/                          # Resources
│   │   └── assets/
│   │       ├── runtime/                  # Node.js runtime
│   │       │   ├── node/<abi>/bin/node
│   │       │   └── engine/engine.js
│   │       └── toolchain/                # Build tools
│   │           ├── aapt2/
│   │           ├── d8/
│   │           └── android-25/
│   └── build.gradle.kts
└── build.gradle.kts
```

## 런타임 설정

`assets/runtime/` 및 `assets/toolchain/` 디렉토리에 필요한 바이너리를 배치해야 합니다.
자세한 내용은 각 디렉토리의 README.md를 참조하세요.

## 사용법

1. 앱 실행
2. 엔진이 자동으로 시작됨
3. 콘솔에서 명령 입력
4. `/codegen <prompt>` - 코드 생성
5. `/build` - APK 빌드
6. `help` - 도움말

## 라이선스

MIT License
