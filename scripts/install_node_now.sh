#!/bin/bash
set -e

PROJECT_DIR="/Users/yongheelee/myspace/k-min/gemini-sibling"
ASSETS_DIR="$PROJECT_DIR/app/src/main/assets"
NODE_DEST="$ASSETS_DIR/runtime/node/arm64-v8a/bin/node"

echo "=== Node.js ARM64 바이너리 설치 스크립트 ==="

TEMP_DIR=$(mktemp -d)
echo "임시 디렉토리: $TEMP_DIR"
cd "$TEMP_DIR"

echo "1. Termux nodejs 패키지 다운로드..."
curl -fsSL -o nodejs.deb "https://packages.termux.dev/apt/termux-main/pool/main/n/nodejs/nodejs_25.3.0-1_aarch64.deb"
ls -lh nodejs.deb

echo "2. 패키지 추출..."
bsdtar -xf nodejs.deb
tar -xJf data.tar.xz

echo "3. Node 바이너리 확인..."
ls -lh ./data/data/com.termux/files/usr/bin/node
file ./data/data/com.termux/files/usr/bin/node

echo "4. 프로젝트에 복사..."
mkdir -p "$(dirname "$NODE_DEST")"
cp ./data/data/com.termux/files/usr/bin/node "$NODE_DEST"
chmod +x "$NODE_DEST"

echo "5. 설치 확인..."
ls -lh "$NODE_DEST"
file "$NODE_DEST"

echo ""
echo "✅ Node.js ARM64 바이너리 설치 완료!"
echo "위치: $NODE_DEST"

# 정리
rm -rf "$TEMP_DIR"
