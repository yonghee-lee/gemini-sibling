#!/bin/bash
# 
# Termux 라이브러리 및 의존성 다운로드 스크립트 (자동화)
# Node.js 바이너리 및 필요한 모든 공유 라이브러리를 재귀적으로 다운로드합니다.
#

set -e

PROJECT_DIR="$(dirname "$0")/.."
cd "$PROJECT_DIR"

echo "=== Termux 의존성 자동 해결 시작 ==="
python3 scripts/download_dependencies.py
