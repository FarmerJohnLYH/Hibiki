#!/usr/bin/env bash
# LLAMA_SRC and ANDROID_NDK_HOME as for native/build.sh. Set QEMU to qemu-aarch64.
set -euo pipefail
native=$(cd "$(dirname "$0")/.." && pwd)
src=$(realpath "${LLAMA_SRC:?}")
bin=$(realpath "${ANDROID_NDK_HOME:?}")/toolchains/llvm/prebuilt/linux-x86_64/bin
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
cmake -DLLAMA_SRC="$src" -P "$native/arm-exact.cmake"
"$bin/aarch64-linux-android26-clang" -march=armv8-a -O3 -DNDEBUG -static \
    -ffunction-sections -fdata-sections -Wl,--gc-sections \
    -I. -I"$src/ggml/include" -I"$src/ggml/src" -I"$src/ggml/src/ggml-cpu" \
    "$native/test/arm-exact.c" -o test
"$bin/llvm-objdump" -d test > test.s
grep -Eq '[[:space:]]sdot[[:space:]]' test.s
"${QEMU:-qemu-aarch64}" -cpu cortex-a53 ./test 0
"${QEMU:-qemu-aarch64}" -cpu max ./test 1
