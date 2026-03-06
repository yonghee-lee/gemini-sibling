# Leda: Gemini CLI Android 내장 통합 여정 (Integration Journey)

이 문서는 Android 애플리케이션인 **Leda**에 Google의 `gemini-cli`를 내장하여 온디바이스(On-device)와 유사한 경험으로 LLM 기능을 활용하기 위해 겪은 시행착오와 최종 해결책을 기록한 기술 보고서입니다.

## 1. 개요 (Overview)

**목표:** Android 기기 내에서 Node.js 런타임을 구동하고, 이를 통해 `gemini-cli`를 실행하여 사용자가 CLI 환경에서 직접 AI와 대화하거나 코드를 생성할 수 있게 한다.

**핵심 과제:**
1.  Android 환경에서 표준 Node.js 바이너리 실행 불가 (libc 호환성 문제).
2.  백그라운드 서비스에서 CLI 프로세스 생명주기 관리.
3.  Non-Interactive 환경에서의 보안 정책(Policy) 우회 및 설정 주입.

## 2. 아키텍처 (Architecture)

다음은 Leda 앱 내에서 Gemini CLI가 구동되는 전체 구조입니다.

```
+-------------------------------------------------+
|              Android Application Layer          |
|                                                 |
|     +-------------------+                       |
|     |  ConsoleActivity  | (User Interface)      |
|     +---------+---------+                       |
|               |  ^                              |
|         Input |  | Output Stream                |
|               v  |                              |
|     +---------+---------+                       |
|     |   EngineService   | (Foreground Service)  |
|     +---------+---------+                       |
|               |                                 |
|               v                                 |
|     +---------+---------+                       |
|     |  ProcessWatchdog  | (Process Management)  |
|     +---------+---------+                       |
|               |                                 |
|               v                                 |
|     +---------+---------+       +---------------+-----------------------+
|     |  ProcessBuilder   +------>|    Internal Storage (filesDir)        |
|     +-------------------+       |                                       |
|       (Native Process)          |  [runtime/]                           |
|                                 |     +--- bin/node (Executable)        |
|                                 |     +--- lib/     (Shared Libraries)  |
|       (LD_LIBRARY_PATH)         |                                       |
|               |                 |  [node_modules/]                      |
|               +---------------->|     +--- @google/gemini-cli           |
|                                 |                                       |
+---------------------------------+---------------------------------------+
```

---

## 3. 핵심 구현 상세: Node.js 바이너리 임베딩

Android는 표준 Linux (glibc)와 다른 Bionic libc를 사용하므로, 일반적인 Node.js 바이너리는 실행되지 않습니다 (`No such file or directory` 에러 발생). 이를 해결하기 위해 **Termux** 프로젝트의 패키지를 활용했습니다.

### 3.1 바이너리 준비 과정 (Preparation)

1.  **Termux 저장소 활용**: Android용으로 빌드된 `nodejs`, `libandroid-support`, `libiconv` 등의 패키지(`.deb`)를 확보했습니다.
2.  **라이브러리 추출**:
    *   `data.tar.xz` 압축을 해제하여 `bin/node` 실행 파일과 `lib/*.so` 공유 라이브러리들을 수집했습니다.
    *   이 라이브러리들은 Node.js가 Bionic libc 환경에서 실행될 수 있도록 돕는 필수 의존성입니다.
3.  **패키징 (Packaging)**:
    *   수집한 파일들을 앱의 `src/main/assets/runtime.zip`으로 압축했습니다.
    *   구조:
        ```text
        runtime.zip
        ├── node/
        │   └── bin/node  <-- 실행 파일
        └── lib/          <-- libandroid-support.so 등
        ```

### 3.2 런타임 실행 (Runtime Execution)

앱 실행 시 `AssetsUnpacker`가 `runtime.zip`을 내부 저장소(`filesDir`)로 추출하고, `bin/node`에 실행 권한(`chmod +x`)을 부여합니다.

가장 중요한 점은 **`EngineService.kt`에서 프로세스를 실행할 때 환경 변수를 설정하는 것**입니다.

```kotlin
// EngineService.kt (개념 코드)
val pb = ProcessBuilder(nodeExecutable, cliScript)
val env = pb.environment()

// 핵심: 동적 링커가 공유 라이브러리를 찾을 수 있도록 경로 지정
env["LD_LIBRARY_PATH"] = "$filesDir/runtime/lib" 
env["HOME"] = "$filesDir/home"
env["TMPDIR"] = "$cacheDir"

pb.start()
```

이 설정이 없으면 `node` 실행 시 "공유 라이브러리를 찾을 수 없다"는 에러와 함께 즉시 종료됩니다.

---

## 4. 트러블슈팅 및 해결 과정 (Troubleshooting)

### 4.1 "Node: Not Found" 에러 (초기 실패)

*   **증상**: 파일이 존재함에도 `IOException: error=2, No such file or directory` 발생.
*   **원인**: 바이너리의 인터프리터 경로가 `/lib64/ld-linux-x86-64.so.2`로 고정되어 있었으나, Android에는 해당 경로가 없음.
*   **시도**:
    1.  Shell Script Wrapper (`node_wrapper.sh`) 사용 시도 -> 쉘 환경 차이로 실패.
    2.  `Runtime.exec` 사용 시도 -> 환경 변수 제어 불가로 실패.
*   **해결**: 
    1.  Termux 바이너리 사용 (Android 링커 호환).
    2.  Wrapper Script를 제거하고 `ProcessBuilder`로 바이너리를 **직접 실행**하며 `LD_LIBRARY_PATH`를 주입하는 방식으로 아키텍처 단순화.

### 4.2 "Tool Execution Denied by Policy" (정책 차단)

*   **증상**: 로그인은 성공했으나, `codebase_investigator` 등 도구 실행 시 "Permission denied" 에러 발생.
*   **원인**: `gemini-cli`의 `PolicyEngine`은 실행 환경이 **Non-Interactive** (TTY가 아님)일 경우, 보안을 위해 사용자 승인 요청(`ASK_USER`)을 자동으로 거부(`DENY`)로 변환함. Android의 `ProcessBuilder`는 TTY를 제공하지 않음.
*   **해결 (Source Patching)**:
    *   `gemini-cli` 패키지 내 `config.js`를 직접 수정하여 정책을 완화함.
    *   수정 내용:
        ```javascript
        // config.js
        policyEngineConfig.nonInteractive = false; // 강제로 Interactive 모드로 인식
        policyEngineConfig.defaultDecision = 'ALLOW'; // 기본값을 허용으로 변경
        policyEngineConfig.rules.push({ decision: 'ALLOW', priority: 10000 }); // 모든 도구 허용 규칙 추가
        ```

### 4.3 신규 프로젝트 설정 주입 (Project Scaffolding)

*   **요구사항**: 사용자가 매번 설정을 변경하지 않아도 되도록, 프로젝트 생성 시 "Auto Edit" 모드가 기본값이 되어야 함.
*   **해결**: `ProjectScaffolder.kt`에서 `.gemini/settings.json` 생성 로직 수정.
    ```json
    {
      "tools": {
        "approvalMode": "auto_edit",
        "shell": { "enableInteractiveShell": true },
        "disableLLMCorrection": false
      }
    }
    ```

## 5. 결론 및 향후 과제

이제 Leda 앱은 Android 기기 내에서 독립적인 Node.js 런타임을 통해 Gemini CLI를 완벽하게 구동합니다. 사용자는 별도의 서버나 복잡한 설정 없이 앱 내 터미널에서 AI 에이전트 기능을 활용할 수 있습니다.

**향후 과제:**
- [ ] `node_modules` 용량 최적화 (불필요한 파일 제거).
- [ ] TTY (Pseudo Terminal) 라이브러리 도입을 통한 진정한 Interactive Shell 지원 검토.
