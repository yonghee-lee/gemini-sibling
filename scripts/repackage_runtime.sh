#!/bin/bash
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
RUNTIME_SOURCE="$PROJECT_ROOT/app/src/main/runtime_source"
ASSETS_DIR="$PROJECT_ROOT/app/src/main/assets"
RUNTIME_ZIP="$ASSETS_DIR/runtime.zip"

echo "Repackaging runtime.zip..."
echo "Source: $RUNTIME_SOURCE"
echo "Destination: $RUNTIME_ZIP"

if [ ! -d "$RUNTIME_SOURCE" ]; then
    echo "Error: runtime_source directory not found!"
    exit 1
fi

mkdir -p "$ASSETS_DIR"

# Copy gradle-wrapper.jar from host project specific location if not present in runtime source
HOST_WRAPPER="$PROJECT_ROOT/gradle/wrapper/gradle-wrapper.jar"
if [ -f "$HOST_WRAPPER" ]; then
    echo "Copying gradle-wrapper.jar from host..."
    cp "$HOST_WRAPPER" "$RUNTIME_SOURCE/gradle-wrapper.jar"
else
    echo "WARNING: gradle-wrapper.jar not found at $HOST_WRAPPER"
fi

# Navigate to source directory to zip relative paths
cd "$RUNTIME_SOURCE"

# Remove existing zip to ensure clean build and avoid prompts
rm -f "$RUNTIME_ZIP"

# Zip contents, excluding potential garbage files
# -r: recursive
# -q: quiet
zip -r "$RUNTIME_ZIP" . -x "*.DS_Store" "node_modules/.bin/*"

echo "runtime.zip created successfully."
ls -lh "$RUNTIME_ZIP"
