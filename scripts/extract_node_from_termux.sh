#!/bin/bash
#
# Termux에서 Node.js 바이너리 추출 스크립트
# 이 스크립트를 ADB로 실행하세요
#
# 사용법: 
#   adb push extract_node_from_termux.sh /sdcard/
#   adb shell sh /sdcard/extract_node_from_termux.sh
#

echo "=== Termux Node.js 바이너리 추출 ==="

TERMUX_PREFIX="/data/data/com.termux/files/usr"
OUTPUT_DIR="/sdcard/node_binaries"

# 출력 디렉토리 생성
mkdir -p "$OUTPUT_DIR"

# Termux 설치 확인
if [ ! -d "$TERMUX_PREFIX" ]; then
    echo "❌ Termux가 설치되어 있지 않습니다."
    echo ""
    echo "다음 단계를 따라주세요:"
    echo "1. F-Droid에서 Termux 설치"
    echo "2. Termux 실행 후: pkg update && pkg install nodejs"
    echo "3. 이 스크립트 다시 실행"
    exit 1
fi

# Node.js 설치 확인
if [ ! -f "$TERMUX_PREFIX/bin/node" ]; then
    echo "❌ Termux에 Node.js가 설치되어 있지 않습니다."
    echo ""
    echo "Termux에서 다음 명령을 실행하세요:"
    echo "  pkg install nodejs"
    exit 1
fi

# 바이너리 복사
echo "Node.js 바이너리 복사 중..."
cp "$TERMUX_PREFIX/bin/node" "$OUTPUT_DIR/node"

# 버전 확인
NODE_VERSION=$("$TERMUX_PREFIX/bin/node" --version 2>/dev/null || echo "unknown")
echo "Node.js 버전: $NODE_VERSION"

# 아키텍처 확인
ARCH=$(uname -m)
echo "아키텍처: $ARCH"

# 파일 정보
ls -lh "$OUTPUT_DIR/node"

echo ""
echo "✅ 추출 완료!"
echo "파일 위치: $OUTPUT_DIR/node"
echo ""
echo "PC에서 다음 명령으로 가져오세요:"
echo "  adb pull /sdcard/node_binaries/node ./node"
