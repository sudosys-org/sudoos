#!/usr/bin/env bash
# Builds libtermux.so (the terminal's PTY JNI, scripts/libtermux/termux_pty.c)
# with 16 KB page alignment, which Google Play requires, into
# app/src/play/jniLibs/<abi>/. The Play build uses it instead of the 4 KB-aligned
# prebuilt from the terminal-emulator AAR; the full build keeps the prebuilt.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
NDK="${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* | sort -V | tail -1)}"
BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
API=26 # app minSdk
for pair in "arm64-v8a:aarch64-linux-android" "x86_64:x86_64-linux-android"; do
  abi="${pair%%:*}"; triple="${pair##*:}"
  out="$ROOT/app/src/play/jniLibs/$abi"; mkdir -p "$out"
  "$BIN/${triple}${API}-clang" -shared -fPIC -O2 -Wall -Wextra \
    -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 -Wl,--build-id=sha1 \
    -o "$out/libtermux.so" "$ROOT/scripts/libtermux/termux_pty.c"
  "$BIN/llvm-strip" --strip-unneeded "$out/libtermux.so"
  echo "built $abi: $(readelf -lW "$out/libtermux.so" | awk '/LOAD/{print $NF}' | sort -u | tr '\n' ' ')"
done
