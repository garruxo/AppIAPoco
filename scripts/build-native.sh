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
 local name=$1 arch=$2 extra=${3:-}
 cmake -S .native/llama -B ".native/build$name" -G Ninja \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DBUILD_SHARED_LIBS=OFF -DGGML_NATIVE=OFF ${arch:+-DGGML_CPU_ARM_ARCH=$arch} \
  -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DLLAMA_OPENSSL=OFF -DGGML_BACKEND_DL=OFF \
  -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_TOOLS=ON -DLLAMA_BUILD_SERVER=ON $extra
 if [[ -n $arch ]]; then grep -q -- "-march=$arch" ".native/build$name/build.ninja" || { echo "La variante $name no aplica -march=$arch"; exit 1; }; fi
 cmake --build ".native/build$name" --target llama-server -j "${BUILD_JOBS:-2}"
 install -m 755 ".native/build$name/bin/llama-server" "app/src/main/jniLibs/arm64-v8a/libllama-server$name.so"
}
# OpenCL para GPU Adreno: cabeceras y cargador ICD en el sysroot del NDK (en el móvil se usa el driver del fabricante).
SYSROOT="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot"
if [[ ! -f "$SYSROOT/usr/lib/aarch64-linux-android/libOpenCL.so" ]]; then
 [[ -d .native/OpenCL-Headers ]] || git clone --depth 1 https://github.com/KhronosGroup/OpenCL-Headers .native/OpenCL-Headers
 [[ -d .native/OpenCL-ICD-Loader ]] || git clone --depth 1 https://github.com/KhronosGroup/OpenCL-ICD-Loader .native/OpenCL-ICD-Loader
 cp -r .native/OpenCL-Headers/CL "$SYSROOT/usr/include/"
 cmake -S .native/OpenCL-ICD-Loader -B .native/build-icd -G Ninja -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DOPENCL_ICD_LOADER_HEADERS_DIR="$SYSROOT/usr/include" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=24 -DANDROID_STL=c++_shared
 cmake --build .native/build-icd -j "${BUILD_JOBS:-2}"
 cp .native/build-icd/libOpenCL.so "$SYSROOT/usr/lib/aarch64-linux-android/"
fi
build "" ""
build "-dotprod" "armv8.2-a+dotprod+fp16"
build "-i8mm" "armv8.2-a+dotprod+i8mm+fp16"
build "-opencl" "armv8.2-a+dotprod+fp16" "-DGGML_OPENCL=ON -DGGML_OPENCL_EMBED_KERNELS=ON -DGGML_OPENCL_USE_ADRENO_KERNELS=ON"
cp .native/llama/LICENSE app/src/main/assets/llama-license.txt
