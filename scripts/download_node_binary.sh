#!/bin/bash
#
# Node.js Android ARM64 바이너리 직접 다운로드
# Termux 공식 패키지 미러에서 다운로드
#

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
ASSETS_DIR="$PROJECT_ROOT/app/src/main/assets"

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

echo "=== Node.js Android ARM64 바이너리 다운로드 ==="
echo ""

# 디렉토리 생성
mkdir -p "$ASSETS_DIR/runtime/node/arm64-v8a/bin"
mkdir -p "$ASSETS_DIR/runtime/node/armeabi-v7a/bin"

TEMP_DIR=$(mktemp -d)
cd "$TEMP_DIR"

echo "임시 디렉토리: $TEMP_DIR"
echo ""

# ============================================================
# 방법 1: nicolo-ribaudo의 prebuilt 바이너리 (추천)
# ============================================================
download_prebuilt() {
    echo -e "${YELLOW}방법 1: Prebuilt 바이너리 다운로드 시도...${NC}"
    
    # Node.js 18.x prebuilt for Android
    RELEASES=(
        "https://github.com/nicolo-ribaudo/node-prebuilt/releases/download/v18.17.1/node-v18.17.1-android-arm64"
        "https://github.com/nicolo-ribaudo/nicolo-ribaudo.github.io/raw/main/node-prebuilt/v18.17.1/node-v18.17.1-android-arm64"
    )
    
    for url in "${RELEASES[@]}"; do
        echo "   시도: $url"
        if curl -fsSL -o "node-arm64" "$url" 2>/dev/null; then
            if file "node-arm64" | grep -q "ELF"; then
                chmod +x "node-arm64"
                cp "node-arm64" "$ASSETS_DIR/runtime/node/arm64-v8a/bin/node"
                echo -e "${GREEN}   ✓ ARM64 바이너리 다운로드 성공${NC}"
                return 0
            fi
        fi
    done
    
    return 1
}

# ============================================================
# 방법 2: Termux 패키지에서 추출
# ============================================================
download_from_termux() {
    echo -e "${YELLOW}방법 2: Termux 패키지에서 추출 시도...${NC}"
    
    # Termux 패키지 미러
    TERMUX_MIRROR="https://packages.termux.dev/apt/termux-main/pool/main/n/nodejs"
    
    # 패키지 목록 가져오기
    echo "   패키지 목록 조회 중..."
    
    # 최신 nodejs deb 패키지 찾기 (aarch64)
    PACKAGE_URL=$(curl -fsSL "https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-aarch64/Packages" 2>/dev/null | \
        grep -A 20 "^Package: nodejs$" | \
        grep "^Filename:" | \
        head -1 | \
        awk '{print $2}')
    
    if [ -n "$PACKAGE_URL" ]; then
        FULL_URL="https://packages.termux.dev/apt/termux-main/$PACKAGE_URL"
        echo "   다운로드: $FULL_URL"
        
        if curl -fsSL -o "nodejs.deb" "$FULL_URL"; then
            # deb 파일 추출
            ar x nodejs.deb
            tar xf data.tar.* 2>/dev/null || tar xf data.tar.xz 2>/dev/null
            
            if [ -f "./data/data/com.termux/files/usr/bin/node" ]; then
                cp "./data/data/com.termux/files/usr/bin/node" "$ASSETS_DIR/runtime/node/arm64-v8a/bin/node"
                chmod +x "$ASSETS_DIR/runtime/node/arm64-v8a/bin/node"
                echo -e "${GREEN}   ✓ Termux 패키지에서 ARM64 바이너리 추출 성공${NC}"
                return 0
            fi
        fi
    fi
    
    return 1
}

# ============================================================
# 방법 3: NodeJS Mobile 프로젝트
# ============================================================
download_nodejs_mobile() {
    echo -e "${YELLOW}방법 3: NodeJS Mobile 바이너리 시도...${NC}"
    
    # nodejs-mobile 프리빌드
    MOBILE_URL="https://github.com/nicolo-ribaudo/nicolo-ribaudo.github.io/raw/main/node-prebuilt"
    
    for version in "v20.11.0" "v18.19.0" "v18.17.1"; do
        url="$MOBILE_URL/$version/node-$version-android-arm64"
        echo "   시도: $url"
        if curl -fsSL -o "node-mobile" "$url" 2>/dev/null; then
            if file "node-mobile" | grep -q "ELF"; then
                chmod +x "node-mobile"
                cp "node-mobile" "$ASSETS_DIR/runtime/node/arm64-v8a/bin/node"
                echo -e "${GREEN}   ✓ NodeJS Mobile ARM64 바이너리 다운로드 성공 ($version)${NC}"
                return 0
            fi
        fi
    done
    
    return 1
}

# ============================================================
# 메인 실행
# ============================================================
main() {
    local success=false
    
    if download_prebuilt; then
        success=true
    elif download_from_termux; then
        success=true
    elif download_nodejs_mobile; then
        success=true
    fi
    
    cd "$PROJECT_ROOT"
    rm -rf "$TEMP_DIR"
    
    if [ "$success" = true ]; then
        echo ""
        echo -e "${GREEN}════════════════════════════════════════════════════════════${NC}"
        echo -e "${GREEN}✅ Node.js ARM64 바이너리가 성공적으로 설치되었습니다!${NC}"
        echo -e "${GREEN}════════════════════════════════════════════════════════════${NC}"
        echo ""
        echo "파일 위치: $ASSETS_DIR/runtime/node/arm64-v8a/bin/node"
        ls -lh "$ASSETS_DIR/runtime/node/arm64-v8a/bin/node"
    else
        echo ""
        echo -e "${RED}════════════════════════════════════════════════════════════${NC}"
        echo -e "${RED}❌ 자동 다운로드에 실패했습니다.${NC}"
        echo -e "${RED}════════════════════════════════════════════════════════════${NC}"
        echo ""
        echo "수동으로 Node.js ARM 바이너리를 얻는 방법:"
        echo ""
        echo "1. Termux 앱에서 추출:"
        echo "   - Android 기기에 Termux 설치 (F-Droid)"
        echo "   - pkg install nodejs 실행"
        echo "   - adb pull /data/data/com.termux/files/usr/bin/node"
        echo ""
        echo "2. 직접 빌드:"
        echo "   - https://github.com/nicolo-ribaudo/node-prebuilt"
        echo ""
        echo "바이너리를 다음 위치에 복사하세요:"
        echo "   $ASSETS_DIR/runtime/node/arm64-v8a/bin/node"
        exit 1
    fi
}

main "$@"
