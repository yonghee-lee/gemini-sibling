#!/bin/bash
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
RUNTIME_SOURCE="$PROJECT_ROOT/app/src/main/runtime_source"

# URLs
# JDK: Manual installation required for Android 7
# Gradle: 6.7.1 for AGP 4.2.0
GRADLE_URL="https://services.gradle.org/distributions/gradle-6.7.1-bin.zip"
# Android SDK Tools (AArch64) - termux compatible
SDK_TOOLS_URL="https://github.com/rendiix/termux-aapt/releases/download/termux-sdk-tools-34.0.0/termux-sdk-tools-34.0.0.tar.xz"

# Local Paths
LOCAL_SDK_HOME="$HOME/Library/Android/sdk"
LOCAL_BUILD_TOOLS="$LOCAL_SDK_HOME/build-tools/34.0.0"
LOCAL_PLATFORM="$LOCAL_SDK_HOME/platforms/android-34"

echo "=== Fetching Runtime Assets (Android 7 Compatibility Mode) ==="
echo "Target: $RUNTIME_SOURCE"

# 1. Fetch JDK (Termux OpenJDK 17 - PIE + Bionic compatible)
echo ""
echo "--- 1. Setting up OpenJDK 17 (Termux AArch64) ---"
JDK_URL="https://packages.termux.dev/apt/termux-main/pool/main/o/openjdk-17/openjdk-17_17.0.18_aarch64.deb"

if [ -d "$RUNTIME_SOURCE/jdk" ] && [ -f "$RUNTIME_SOURCE/jdk/bin/javac" ]; then
    echo "JDK directory exists. Skipping."
else
    echo "Downloading OpenJDK 17 (Termux)..."
    curl -L -o "$RUNTIME_SOURCE/openjdk17.deb" "$JDK_URL"
    
    echo "Extracting .deb (using Python)..."
    python3 -c "
import os, subprocess
deb_path = '$RUNTIME_SOURCE/openjdk17.deb'
out_dir = '$RUNTIME_SOURCE/jdk_temp'
os.makedirs(out_dir, exist_ok=True)
with open(deb_path, 'rb') as f:
    magic = f.read(8)
    while True:
        header = f.read(60)
        if len(header) < 60: break
        name = header[0:16].decode().strip().rstrip('/')
        size = int(header[48:58].decode().strip())
        if 'data.tar' in name:
            data = f.read(size)
            ext = name.split('.')[-1]
            tmp = out_dir + '/data.tar.' + ext
            with open(tmp, 'wb') as out: out.write(data)
            subprocess.run(['tar', '-xf', tmp, '-C', out_dir], check=True)
            os.remove(tmp)
            break
        f.seek(size + (size % 2), 1)
"
    
    # Find the JDK root in the extracted Termux prefix path
    JDK_JAVAC=$(find "$RUNTIME_SOURCE/jdk_temp" -name "javac" -type f | head -n 1)
    
    if [ -n "$JDK_JAVAC" ]; then
        JDK_ROOT=$(dirname "$(dirname "$JDK_JAVAC")")
        echo "Found JDK root at $JDK_ROOT"
        mkdir -p "$RUNTIME_SOURCE/jdk"
        cp -r "$JDK_ROOT"/* "$RUNTIME_SOURCE/jdk/"
        chmod +x "$RUNTIME_SOURCE/jdk/bin/"*
        echo "JDK 17 setup complete."
    else
        echo "ERROR: Could not locate JDK root (bin/javac) in extracted archive."
        find "$RUNTIME_SOURCE/jdk_temp" -maxdepth 3
        exit 1
    fi
    
    rm -rf "$RUNTIME_SOURCE/jdk_temp" "$RUNTIME_SOURCE/openjdk17.deb"
fi

# 2. Fetch Gradle
echo ""
echo "--- 2. Setting up Gradle 6.7.1 ---"
if [ -d "$RUNTIME_SOURCE/gradle" ]; then
     echo "Gradle directory exists. Skipping."
else
    echo "Downloading Gradle..."
    curl -L -o "$RUNTIME_SOURCE/gradle.zip" "$GRADLE_URL"
    unzip -q "$RUNTIME_SOURCE/gradle.zip" -d "$RUNTIME_SOURCE"
    mv "$RUNTIME_SOURCE/gradle-6.7.1" "$RUNTIME_SOURCE/gradle"
    rm "$RUNTIME_SOURCE/gradle.zip"
    echo "Gradle setup complete."
fi

# 3. Setup Android SDK Tools
echo ""
echo "--- 3. Setting up Android SDK Tools ---"
mkdir -p "$RUNTIME_SOURCE/sdk/build-tools/34.0.0"
mkdir -p "$RUNTIME_SOURCE/sdk/build-tools/34.0.0/lib"
mkdir -p "$RUNTIME_SOURCE/sdk/platforms/android-34"

# SDK Tools (Linux AArch64)
if [ -f "$RUNTIME_SOURCE/sdk/build-tools/34.0.0/aapt2" ]; then
    echo "SDK tools exist. Skipping."
else
    echo "Downloading SDK Tools (Termux/Android Compatible)..."
    curl -L -o "$RUNTIME_SOURCE/sdk_tools.tar.xz" "$SDK_TOOLS_URL"
    echo "Extracting SDK tools..."
    tar -xf "$RUNTIME_SOURCE/sdk_tools.tar.xz" -C "$RUNTIME_SOURCE/sdk/build-tools/34.0.0"
    chmod +x "$RUNTIME_SOURCE/sdk/build-tools/34.0.0/"*
    rm "$RUNTIME_SOURCE/sdk_tools.tar.xz"
    echo "SDK Tools setup complete."
fi

# Local Tools: d8.jar, apksigner.jar (Platform Independent Jars)
echo "Copying local tools from $LOCAL_BUILD_TOOLS..."
if [ -f "$LOCAL_BUILD_TOOLS/lib/d8.jar" ]; then
    cp "$LOCAL_BUILD_TOOLS/lib/d8.jar" "$RUNTIME_SOURCE/sdk/build-tools/34.0.0/lib/"
else
    echo "WARNING: d8.jar not found in local SDK!"
fi

if [ -f "$LOCAL_BUILD_TOOLS/lib/apksigner.jar" ]; then
    cp "$LOCAL_BUILD_TOOLS/lib/apksigner.jar" "$RUNTIME_SOURCE/sdk/build-tools/34.0.0/lib/"
else
    echo "WARNING: apksigner.jar not found in local SDK!"
fi

# 4. Setup Android Platform
echo ""
echo "--- 4. Setting up Android Platform ---"
PLATFORM_DIR="$RUNTIME_SOURCE/sdk/platforms/android-34"
mkdir -p "$PLATFORM_DIR"

if [ -f "$LOCAL_PLATFORM/android.jar" ]; then
    cp "$LOCAL_PLATFORM/android.jar" "$PLATFORM_DIR/"
    echo "Copied android.jar."
else
    echo "ERROR: android.jar not found in $LOCAL_PLATFORM"
fi

echo ""
echo "=== Runtime Assets Fetch Complete ==="
echo "Please verify contents of $RUNTIME_SOURCE"
