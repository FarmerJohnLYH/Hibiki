#!/usr/bin/env bash
# Usage: LLAMA_SRC=/path/to/llama.cpp ANDROID_NDK_HOME=/path/to/android-ndk-r28c bash native/build.sh
set -euo pipefail
cd "$(dirname "$0")"
src=${LLAMA_SRC:?Path to llama.cpp v1.2.0 required}
ndk=${ANDROID_NDK_HOME:?Android NDK r28c required}
out=${NATIVE_OUT:-$PWD/out}
abis=(arm64-v8a x86_64)
if (( $# > 0 )); then abis=("$@"); fi
for abi in "${abis[@]}"; do
    dir="$out/build-$abi"
    flags=()
    if [[ $abi = x86_64 || $abi = arm64-v8a ]]; then
        flags+=("-DCMAKE_C_FLAGS_RELEASE=-O3 -DNDEBUG -g0" "-DCMAKE_CXX_FLAGS_RELEASE=-O3 -DNDEBUG -g0")
    fi
    cmake -GNinja -S . -B "$dir" -DLLAMA_SRC="$src" -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static \
        -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DCMAKE_EXPORT_COMPILE_COMMANDS=ON "${flags[@]}"
    cmake --build "$dir" --parallel "${JOBS:-2}" --target "${H_TARGET:-hibikimt}"
    if [[ ${H_TARGET:-hibikimt} = hibikimt ]]; then
        mkdir -p "$out/$abi"
        "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded \
            -o "$out/$abi/libhibikimt.so" "$dir/libhibikimt.so"
        sha256sum "$out/$abi/libhibikimt.so"
    fi
done
