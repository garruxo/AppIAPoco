#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_NDK_HOME:?Configura ANDROID_NDK_HOME}"
REF=${LLAMA_REF:-master}
mkdir -p .native app/src/main/assets app/src/main/jniLibs/arm64-v8a
if [[ ! -d .native/llama/.git ]]; then git init .native/llama; git -C .native/llama remote add origin https://github.com/ggml-org/llama.cpp.git; fi
git -C .native/llama fetch --depth 1 origin "$REF"
git -C .native/llama checkout --detach FETCH_HEAD
git -C .native/llama rev-parse HEAD > app/src/main/assets/llama-version.txt
# Tres variantes: la app elige en el móvil la más rápida que admite su CPU (i8mm > dotprod > básica).
build() {
 local name=$1 arch=$2
 cmake -S .native/llama -B ".native/build$name" -G Ninja \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DBUILD_SHARED_LIBS=OFF -DGGML_NATIVE=OFF ${arch:+-DGGML_CPU_ARM_ARCH=$arch} \
  -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DLLAMA_OPENSSL=OFF -DGGML_BACKEND_DL=OFF \
  -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_TOOLS=ON -DLLAMA_BUILD_SERVER=ON
 if [[ -n $arch ]]; then grep -q -- "-march=$arch" ".native/build$name/build.ninja" || { echo "La variante $name no aplica -march=$arch"; exit 1; }; fi
 cmake --build ".native/build$name" --target llama-server -j "${BUILD_JOBS:-2}"
 install -m 755 ".native/build$name/bin/llama-server" "app/src/main/jniLibs/arm64-v8a/libllama-server$name.so"
}
build "" ""
build "-dotprod" "armv8.2-a+dotprod+fp16"
build "-i8mm" "armv8.2-a+dotprod+i8mm+fp16"
cp .native/llama/LICENSE app/src/main/assets/llama-license.txt
