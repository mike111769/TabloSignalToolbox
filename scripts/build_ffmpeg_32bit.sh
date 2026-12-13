#!/usr/bin/env bash
set -euo pipefail

# Build the maintained FFmpegKit fork for the ONN box's 32-bit ARM userspace.
# Based on the maintainer's docs/BUILD.md. Requires Ubuntu/Linux, JDK 17,
# Android SDK command-line tools, and Android NDK r27c.

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK_ROOT="${ANDROID_SDK_ROOT:-$HOME/android-sdk}"
NDK_VERSION="27.2.12479018"
NDK_ROOT="${ANDROID_NDK_ROOT:-$SDK_ROOT/ndk/$NDK_VERSION}"
BUILD_ROOT="$ROOT/build/ffmpegkit-maintained"
REPO_URL="https://github.com/ffmpegkit-maintained/ffmpeg-kit.git"

if ! command -v git >/dev/null 2>&1; then
  echo "ERROR: git is missing. Install git and rerun this script." >&2
  exit 1
fi
if ! command -v java >/dev/null 2>&1; then
  echo "ERROR: Java is missing. Install OpenJDK 17 and rerun." >&2
  exit 1
fi
if [[ ! -d "$NDK_ROOT" ]]; then
  echo "ERROR: Android NDK r27c not found at: $NDK_ROOT" >&2
  echo "Install it with sdkmanager: sdkmanager 'ndk;$NDK_VERSION'" >&2
  echo "Then export ANDROID_NDK_ROOT to that NDK directory if needed." >&2
  exit 1
fi

export ANDROID_SDK_ROOT="$SDK_ROOT"
export ANDROID_NDK_ROOT="$NDK_ROOT"

mkdir -p "$BUILD_ROOT"
if [[ ! -d "$BUILD_ROOT/.git" ]]; then
  git clone --recurse-submodules "$REPO_URL" "$BUILD_ROOT"
else
  git -C "$BUILD_ROOT" pull --ff-only
  git -C "$BUILD_ROOT" submodule update --init --recursive
fi

cd "$BUILD_ROOT/android-8.1-lts"
echo "Building maintained FFmpegKit for 32-bit ARM (armeabi-v7a)..."
# Keep the ARMv7 variants; explicitly exclude all 64-bit and x86 ABIs.
./android.sh --lts --full --api-level=21 --enable-android-media-codec --enable-android-zlib \
  --disable-lib-gnutls \
  --disable-arm64-v8a --disable-x86 --disable-x86-64

AAR="$BUILD_ROOT/android-8.1-lts/prebuilt/bundle-android-aar-lts/ffmpeg-kit/ffmpeg-kit.aar"
if [[ ! -f "$AAR" ]]; then
  echo "ERROR: Expected AAR was not produced at: $AAR" >&2
  echo "Inspect the FFmpegKit build output under: $BUILD_ROOT/prebuilt" >&2
  exit 1
fi

# Confirm the resulting AAR really contains 32-bit ARM native libraries.
if ! unzip -l "$AAR" | grep -q 'jni/armeabi-v7a/'; then
  echo "ERROR: The generated AAR does not contain jni/armeabi-v7a/." >&2
  echo "Refusing to copy a package that cannot run on the ONN box." >&2
  exit 1
fi

mkdir -p "$ROOT/app/libs"
cp "$AAR" "$ROOT/app/libs/ffmpeg-kit.aar"

git -C "$BUILD_ROOT" rev-parse HEAD > "$ROOT/app/libs/FFmpegKit-source-commit.txt"
echo
echo "SUCCESS: 32-bit FFmpegKit AAR installed at: app/libs/ffmpeg-kit.aar"
echo "Source commit recorded in: app/libs/FFmpegKit-source-commit.txt"
echo "Next: open the TabloSignalToolbox folder in Android Studio and build the APK."
