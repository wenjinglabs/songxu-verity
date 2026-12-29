#!/bin/bash
set -eu
cd "$(dirname "$0")"
base="${BUILD_DIR:-$PWD/build}"
mkdir -p "$base/llama"
if [ ! -f "$base/llama.tar.gz" ]; then
  curl -fLsS --retry 2 https://codeload.github.com/ggml-org/llama.cpp/tar.gz/refs/tags/b5401 -o "$base/llama.tar.gz"
fi
echo "140f105308371c79e5a7f2f0e111481c24ff1342e44cae2bc0cedd2808d8e24c  $base/llama.tar.gz" | shasum -a 256 -c -
tar -xzf "$base/llama.tar.gz" --strip-components 1 -C "$base/llama" llama.cpp-b5401/{CMakeLists.txt,cmake,src,include,ggml,LICENSE}
sdk="$ANDROID_HOME/cmake/3.22.1/bin"
cm="$sdk/cmake"
target="${1:-android}"
flags=(-DCMAKE_BUILD_TYPE=Release)
if [ "$target" = android ]; then
  ndk="$ANDROID_HOME/ndk/27.0.12077973"
  flags+=("-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_shared -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DGGML_CPU_ARM_ARCH=armv8-a)
fi
"$cm" -G Ninja -DCMAKE_MAKE_PROGRAM="$sdk/ninja" -S . -B "$base/$target" -DENGINE="$base/llama" -DCMAKE_BUILD_TYPE=Release "${flags[@]}"
"$cm" --build "$base/$target" --target verity_dialog -j 3
if [ "$target" = android ]; then
  out=../FCL/src/main/jniLibs/arm64-v8a
  "$ndk"/toolchains/llvm/prebuilt/*/bin/llvm-strip -o "$out/libverity_dialog.so" "$base/android/libverity_dialog.so"
fi
