#!/bin/bash
set -eu
dir="$1"
ndk="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/27.0.12077973}"
cc=$(echo "$ndk"/toolchains/llvm/prebuilt/*/bin/aarch64-linux-android29-clang++)
"$cc" -Os -fno-exceptions -fno-rtti -nostdlib++ -shared -fPIC -Wl,-z,max-page-size=16384,-z,defs,-soname,libsongxuvoice.so -s -I"$dir" dialog/voice.cpp -L"$dir/jniLibs/arm64-v8a" -lsherpa-onnx-c-api -o "$dir/libsongxuvoice.so"
