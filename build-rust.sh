#!/usr/bin/env bash
# Cross-compiles the Rust core into app/src/main/jniLibs using the NDK's clang.
set -euo pipefail
NDK="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME}}"
BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
cd "$(dirname "$0")"
for pair in aarch64-linux-android:arm64-v8a:aarch64-linux-android26 \
            armv7-linux-androideabi:armeabi-v7a:armv7a-linux-androideabi26 \
            x86_64-linux-android:x86_64:x86_64-linux-android26; do
  IFS=: read -r target abi clang <<<"$pair"
  rustup target add "$target"
  var="CARGO_TARGET_$(echo "$target" | tr 'a-z-' 'A-Z_')"
  env "${var}_LINKER=$BIN/$clang-clang" "${var}_RUSTFLAGS=-C link-arg=-Wl,-z,max-page-size=16384" \
    cargo build --release --manifest-path core/Cargo.toml --target "$target"
  mkdir -p "app/src/main/jniLibs/$abi"
  cp "core/target/$target/release/libwaywatch_core.so" "app/src/main/jniLibs/$abi/"
done
