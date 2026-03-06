#!/bin/bash
#
# Gemini Sibling - Binary Setup Script
# Android 7.1.1 (API 25)용 바이너리 자동 설치
#
# 사용법: ./scripts/setup_binaries.sh
#

set -e

# 색상 정의
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

# 프로젝트 루트 디렉토리
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
ASSETS_DIR="$PROJECT_ROOT/app/src/main/assets"

# 바이너리 버전
NODE_VERSION="18.19.0"  # LTS 버전
BUILD_TOOLS_VERSION="34.0.0"

echo -e "${BLUE}╔════════════════════════════════════════════════════════════╗${NC}"
echo -e "${BLUE}║     Gemini Sibling - Binary Setup Script                   ║${NC}"
echo -e "${BLUE}╚════════════════════════════════════════════════════════════╝${NC}"
echo ""

# ============================================================
# 1. Android SDK 경로 감지
# ============================================================
detect_android_sdk() {
    echo -e "${YELLOW}[1/5] Android SDK 경로 감지 중...${NC}"
    
    if [ -n "$ANDROID_HOME" ]; then
        ANDROID_SDK="$ANDROID_HOME"
    elif [ -n "$ANDROID_SDK_ROOT" ]; then
        ANDROID_SDK="$ANDROID_SDK_ROOT"
    elif [ -d "$HOME/Library/Android/sdk" ]; then
        ANDROID_SDK="$HOME/Library/Android/sdk"
    elif [ -d "$HOME/Android/Sdk" ]; then
        ANDROID_SDK="$HOME/Android/Sdk"
    else
        echo -e "${RED}❌ Android SDK를 찾을 수 없습니다.${NC}"
        echo "   ANDROID_HOME 또는 ANDROID_SDK_ROOT 환경변수를 설정해주세요."
        exit 1
    fi
    
    echo -e "${GREEN}   ✓ Android SDK: $ANDROID_SDK${NC}"
}

# ============================================================
# 2. 디렉토리 구조 생성
# ============================================================
create_directories() {
    echo -e "${YELLOW}[2/5] 디렉토리 구조 생성 중...${NC}"
    
    mkdir -p "$ASSETS_DIR/runtime/node/arm64-v8a/bin"
    mkdir -p "$ASSETS_DIR/runtime/node/armeabi-v7a/bin"
    mkdir -p "$ASSETS_DIR/toolchain/bin"
    mkdir -p "$ASSETS_DIR/toolchain/lib"
    mkdir -p "$ASSETS_DIR/toolchain/framework"
    
    echo -e "${GREEN}   ✓ 디렉토리 생성 완료${NC}"
}

# ============================================================
# 3. Node.js ARM 바이너리 다운로드
# ============================================================
download_nodejs() {
    echo -e "${YELLOW}[3/5] Node.js ARM 바이너리 다운로드 중...${NC}"
    
    TEMP_DIR=$(mktemp -d)
    cd "$TEMP_DIR"
    
    # nodejs-mobile 또는 termux 바이너리 사용
    # 여기서는 unofficial-builds에서 android-arm64 바이너리 활용
    
    # 방법 1: NodeJS Mobile 프리빌드 (권장)
    NODEJS_MOBILE_URL="https://github.com/nicolo-ribaudo/node-prebuilt/releases/download/v18.17.1"
    
    echo "   다운로드: Node.js v${NODE_VERSION} for ARM64..."
    
    # ARM64 다운로드 시도
    if curl -fsSL -o "node-arm64" "${NODEJS_MOBILE_URL}/node-v18.17.1-android-arm64" 2>/dev/null; then
        chmod +x "node-arm64"
        mv "node-arm64" "$ASSETS_DIR/runtime/node/arm64-v8a/bin/node"
        echo -e "${GREEN}   ✓ ARM64 바이너리 설치 완료${NC}"
    else
        echo -e "${YELLOW}   ⚠ 사전 빌드된 ARM64 바이너리를 찾을 수 없습니다.${NC}"
        echo "     대안: Termux에서 Node.js 바이너리 추출"
        create_nodejs_placeholder "arm64-v8a"
    fi
    
    # ARMv7 다운로드 시도
    if curl -fsSL -o "node-arm" "${NODEJS_MOBILE_URL}/node-v18.17.1-android-arm" 2>/dev/null; then
        chmod +x "node-arm"
        mv "node-arm" "$ASSETS_DIR/runtime/node/armeabi-v7a/bin/node"
        echo -e "${GREEN}   ✓ ARMv7 바이너리 설치 완료${NC}"
    else
        echo -e "${YELLOW}   ⚠ 사전 빌드된 ARMv7 바이너리를 찾을 수 없습니다.${NC}"
        create_nodejs_placeholder "armeabi-v7a"
    fi
    
    cd "$PROJECT_ROOT"
    rm -rf "$TEMP_DIR"
}

create_nodejs_placeholder() {
    local ABI=$1
    echo -e "${YELLOW}   플레이스홀더 생성: $ABI${NC}"
    cat > "$ASSETS_DIR/runtime/node/$ABI/bin/README.md" << 'EOF'
# Node.js Binary Required

이 디렉토리에 Node.js ARM 바이너리를 배치해야 합니다.

## 바이너리 얻는 방법

### 방법 1: Termux에서 추출 (권장)
1. Android 기기에 Termux 설치
2. `pkg install nodejs` 실행
3. `/data/data/com.termux/files/usr/bin/node` 파일 추출
4. 이 디렉토리에 `node`로 복사

### 방법 2: NodeJS Mobile 사용
https://github.com/nicolo-ribaudo/node-prebuilt/releases

### 방법 3: 직접 크로스 컴파일
https://github.com/nicolo-ribaudo/nicolo-ribaudo.github.io/tree/main/node-prebuilt

## 파일 배치
- arm64-v8a: 64비트 ARM (대부분의 최신 기기)
- armeabi-v7a: 32비트 ARM (구형 기기)
EOF
}

# ============================================================
# 4. Android Toolchain 및 의존성 설치 (ARM 전용)
# ============================================================
install_toolchain_dependencies() {
    echo -e "${YELLOW}[4/5] ARM용 툴체인 및 의존성 다운로드 중...${NC}"
    echo "   (Termux 저장소에서 aapt2, d8, nodejs 등을 수집합니다)"
    
    if python3 "$SCRIPT_DIR/download_dependencies.py" aarch64; then
        echo -e "${GREEN}   ✓ 툴체인 설치 완료 (aarch64)${NC}"
    else
        echo -e "${RED}   ❌ 툴체인 설치 실패${NC}"
        return 1
    fi
}

# ============================================================
# 5. 검증
# ============================================================
verify_setup() {
    echo -e "${YELLOW}[5/5] 설치 검증 중...${NC}"
    echo ""
    
    local all_ok=true
    
    # Node.js 확인
    echo "   Node.js 바이너리:"
    if [ -f "$ASSETS_DIR/runtime/node/arm64-v8a/bin/node" ]; then
        local size=$(ls -lh "$ASSETS_DIR/runtime/node/arm64-v8a/bin/node" | awk '{print $5}')
        echo -e "   ${GREEN}✓${NC} arm64-v8a/bin/node ($size)"
    else
        echo -e "   ${RED}✗${NC} arm64-v8a/bin/node (없음)"
        all_ok=false
    fi
    
    if [ -f "$ASSETS_DIR/runtime/node/armeabi-v7a/bin/node" ]; then
        local size=$(ls -lh "$ASSETS_DIR/runtime/node/armeabi-v7a/bin/node" | awk '{print $5}')
        echo -e "   ${GREEN}✓${NC} armeabi-v7a/bin/node ($size)"
    else
        echo -e "   ${YELLOW}○${NC} armeabi-v7a/bin/node (선택사항)"
    fi
    
    echo ""
    echo "   SDK 도구:"
    TOOLS_PATH="$ASSETS_DIR/runtime/sdk/build-tools/34.0.0"
    for tool in aapt2 zipalign apksigner node zip unzip; do
        if [ -f "$TOOLS_PATH/$tool" ]; then
            echo -e "   ${GREEN}✓${NC} build-tools/34.0.0/$tool"
        else
            echo -e "   ${RED}✗${NC} build-tools/34.0.0/$tool (없음)"
            all_ok=false
        fi
    done
    
    if [ -f "$ASSETS_DIR/runtime/sdk/platforms/android-25/android.jar" ]; then
        echo -e "   ${GREEN}✓${NC} platforms/android-25/android.jar"
    else
        echo -e "   ${RED}✗${NC} platforms/android-25/android.jar (없음)"
        all_ok=false
    fi
    
    echo ""
    
    if [ "$all_ok" = true ]; then
        echo -e "${GREEN}════════════════════════════════════════════════════════════${NC}"
        echo -e "${GREEN}✅ 모든 바이너리가 준비되었습니다!${NC}"
        echo -e "${GREEN}════════════════════════════════════════════════════════════${NC}"
        echo ""
        echo "다음 명령으로 앱을 빌드하세요:"
        echo -e "  ${BLUE}./gradlew assembleDebug${NC}"
    else
        echo -e "${YELLOW}════════════════════════════════════════════════════════════${NC}"
        echo -e "${YELLOW}⚠️  일부 바이너리가 누락되었습니다.${NC}"
        echo -e "${YELLOW}════════════════════════════════════════════════════════════${NC}"
        echo ""
        echo "누락된 파일들은 README를 참고하여 수동으로 배치해주세요:"
        echo "  - Node.js: $ASSETS_DIR/runtime/node/*/bin/README.md"
        echo "  - SDK 도구: Android SDK Manager에서 설치"
    fi
}

# ============================================================
# 메인 실행
# ============================================================
main() {
    create_directories
    install_toolchain_dependencies
    verify_setup
}

main "$@"
