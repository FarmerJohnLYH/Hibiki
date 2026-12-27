#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
src=$(realpath "${LLAMA_SRC:?}")
bin=$(realpath "${ANDROID_NDK_HOME:?}")/toolchains/llvm/prebuilt/linux-x86_64/bin
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
cmake -DLLAMA_SRC="$src" -P "$here/../arm-exact.cmake"
"$bin/aarch64-linux-android26-clang" -march=armv8-a -O3 -DNDEBUG -static \
    -ffunction-sections -fdata-sections -Wl,--gc-sections \
    -I. -I"$src/ggml/include" -I"$src/ggml/src" -I"$src/ggml/src/ggml-cpu" \
    "$here/test.c" -o test
"$bin/llvm-objdump" -d --no-show-raw-insn --disassemble-symbols=hibiki_sdot_q4_dual,hibiki_sdot_q6_dual,hibiki_sdot_q8_dual,hibiki_sdot_q4_quad,hibiki_sdot_q6_quad test > kernel.s
grep -Eq '[[:space:]]sdot[[:space:]]' kernel.s
if [[ ${DUMP:-0} == 1 ]]; then cat kernel.s; fi
"${QEMU:-qemu-aarch64}" -cpu cortex-a53 ./test 0
"${QEMU:-qemu-aarch64}" -cpu max ./test 1
