#!/usr/bin/env bash
set -euo pipefail

# Regenerates Vessel UniFFI Kotlin bindings and Android libvessel_ffi.so binaries
# from a local checkout of https://github.com/falsisdev/vessel
#
# Usage:
#   ./scripts/update-vessel-ffi.sh /path/to/vessel [release|debug]
#
# Prerequisites:
#   1. Android NDK installed under $ANDROID_HOME/ndk/<version> (or set ANDROID_NDK_HOME)
#   2. rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
#   3. A local clone of https://github.com/falsisdev/vessel (tested with tag v0.8.81)

if [ $# -lt 1 ]; then
  echo "Usage: $0 /path/to/vessel [release|debug]" >&2
  exit 1
fi

VESSEL_DIR="$(cd "$1" && pwd)"
PROFILE="${2:-release}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

if [ ! -f "$VESSEL_DIR/apps/android/build-rust-jni.sh" ]; then
  echo "Error: '$VESSEL_DIR' does not look like a falsisdev/vessel checkout." >&2
  exit 1
fi

bash "$VESSEL_DIR/apps/android/build-rust-jni.sh" "$PROFILE"

for ABI in arm64-v8a armeabi-v7a x86_64; do
  SRC_SO="$VESSEL_DIR/apps/android/app/src/main/jniLibs/$ABI/libvessel_ffi.so"
  DST_DIR="$PROJECT_ROOT/app/src/main/jniLibs/$ABI"
  mkdir -p "$DST_DIR"
  cp "$SRC_SO" "$DST_DIR/libvessel_ffi.so"
  if command -v llvm-strip >/dev/null 2>&1; then
    llvm-strip --strip-unneeded "$DST_DIR/libvessel_ffi.so"
  fi
done

mkdir -p "$PROJECT_ROOT/app/src/main/java/uniffi/vessel_ffi"
cp "$VESSEL_DIR/apps/android/app/src/main/java/uniffi/vessel_ffi/vessel_ffi.kt" \
   "$PROJECT_ROOT/app/src/main/java/uniffi/vessel_ffi/vessel_ffi.kt"

mkdir -p "$PROJECT_ROOT/app/libs"
cp "$VESSEL_DIR/apps/android/maven/org/rustls/rustls-platform-verifier/0.2.0/rustls-platform-verifier-0.2.0.aar" \
   "$PROJECT_ROOT/app/libs/rustls-platform-verifier-0.2.0.aar"

echo "Updated Vessel FFI bindings, jniLibs, and rustls-platform-verifier AAR."
