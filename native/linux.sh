#!/usr/bin/env bash
# Linux test build against desktop llama.cpp libraries from the same source tree.
set -euo pipefail
cd "$(dirname "$0")"
out=${NATIVE_OUT:-$PWD/out}/linux
inc=${JNI_INCLUDE:-${JAVA_HOME:?}/include}
lib=${LLAMA_LIB:-}
src=${LLAMA_SRC:?Path to llama.cpp v1.2.0 required}
mkdir -p "$out"
if [[ -z $lib ]]; then
    cmake -S . -B "$out/build" -GNinja -DCMAKE_BUILD_TYPE=Release -DLLAMA_SRC="$src" -DJNI_INCLUDE_DIRS="$inc;$inc/linux"
    cmake --build "$out/build" --parallel "${JOBS:-2}" --target hibikimt
    cp "$out/build/libhibikimt.so" "$out/libhibikimt.so"
    exit 0
fi
# Fast local testing only. LLAMA_LIB must use the same deferred validation patch.
g++ -O3 -std=c++17 -fPIC -fvisibility=hidden -pthread -Wall -Wextra -Werror -shared \
    -I"$src/include" -I"$src/ggml/include" -I"$inc" -I"$inc/linux" \
    -L"$lib" -Wl,-rpath,"$lib" -Wl,--no-undefined hibikimt.cpp -lllama -lggml-base -o "$out/libhibikimt.so"
