# Toolchain Placeholder

이 디렉토리에는 APK Forge 빌드에 필요한 도구들이 포함되어야 합니다.

## 필요한 파일들

### 1. aapt2 (Android Asset Packaging Tool 2)
- 경로: `aapt2/<abi>/aapt2`
- arm64-v8a 및 armeabi-v7a용 바이너리 필요
- Android SDK Build Tools에서 추출

### 2. d8 (DEX Compiler)
- 경로: `d8/d8.jar`
- Android SDK Build Tools에서 추출
- lib/ 디렉토리도 함께 필요할 수 있음

### 3. android.jar (Android Framework)
- 경로: `android-25/android.jar`
- Android SDK platforms/android-25/에서 복사

### 4. zipalign
- 경로: `zipalign/<abi>/zipalign`
- Android SDK Build Tools에서 추출

### 5. apksigner
- 경로: `apksigner/apksigner.jar`
- Android SDK Build Tools에서 추출
- lib/ 디렉토리도 함께 필요

## 설치 방법

1. Android SDK를 설치합니다
2. Build Tools 버전을 확인합니다 (예: 30.0.3)
3. 해당 도구들을 이 디렉토리로 복사합니다

```bash
# 예시 (Linux/macOS)
ANDROID_SDK=$HOME/Android/Sdk
BUILD_TOOLS=$ANDROID_SDK/build-tools/30.0.3

# aapt2
cp $BUILD_TOOLS/aapt2 toolchain/aapt2/arm64-v8a/

# d8
cp $BUILD_TOOLS/d8.jar toolchain/d8/
cp -r $BUILD_TOOLS/lib toolchain/d8/

# android.jar
cp $ANDROID_SDK/platforms/android-25/android.jar toolchain/android-25/

# zipalign
cp $BUILD_TOOLS/zipalign toolchain/zipalign/arm64-v8a/

# apksigner
cp $BUILD_TOOLS/apksigner.jar toolchain/apksigner/
cp -r $BUILD_TOOLS/lib toolchain/apksigner/
```

## 참고

- 실제 배포 시에는 ARM용 바이너리가 필요합니다
- PC에서 테스트할 때는 x86/x86_64 바이너리 사용
