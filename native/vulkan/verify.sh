#!/usr/bin/env bash
# Cross-compile the production check. Linux runner requires a local Vulkan loader/ICD.
set -euo pipefail
cd "$(dirname "$0")"
native=$(realpath ..)
ndk=${ANDROID_NDK_HOME:?}
tc="$ndk/toolchains/llvm/prebuilt/linux-x86_64"
out=${1:?output directory}
model=${2:?absolute path to Hy-MT3 GGUF}
echo "bae6e591103654ff43ef0de7d1492f6e6df1f955505f6bb2cc52e86fc399a942  $model" | sha256sum -c -
mkdir -p "$out/include"
bash shader.sh "$out"
opts=(-O3 -Wall -Wextra -Werror -std=c++17 -I"$out" q6_vk.cpp check.cpp)
"$tc/bin/aarch64-linux-android26-clang++" "${opts[@]}" -static-libstdc++ -lvulkan \
    -Wl,-z,max-page-size=16384 -o "$out/q6-android"
for dir in vulkan vk_video; do
    ln -sfn "$tc/sysroot/usr/include/$dir" "$out/include/$dir"
done
g++ "${opts[@]}" -I"$out/include" -DHIBIKI_VK_SOFTWARE -l:libvulkan.so.1 -o "$out/q6-host"
"$out/q6-host" "$model" "$out/blocks"
if [[ -n ${LLAMA_SRC:-} && -n ${QEMU:-} ]]; then
    src=$(realpath "$LLAMA_SRC")
    (cd "$out" && cmake -DLLAMA_SRC="$src" -P "$native/arm-exact.cmake")
    "$tc/bin/aarch64-linux-android26-clang" -march=armv8-a -O3 -DNDEBUG -static \
        -ffunction-sections -fdata-sections -Wl,--gc-sections \
        -I"$out" -I"$src/ggml/include" -I"$src/ggml/src" -I"$src/ggml/src/ggml-cpu" \
        check-float.c -o "$out/check-float"
    "$QEMU" -cpu max "$out/check-float" "$model" "$out/blocks"
fi
# Host GCC spells the ARM half type _Float16. This test provides its own
# activation scales and never calls the weight conversion path.
g++ -std=c++17 -O3 -Wall -Wextra -Werror -I. -I.. -D__fp16=_Float16 \
    check-bridge.cpp -o "$out/check-bridge"
"$out/check-bridge"
