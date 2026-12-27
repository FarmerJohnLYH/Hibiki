#!/usr/bin/env bash
set -euo pipefail
tools="${ANDROID_NDK_HOME:?}/shader-tools/linux-x86_64"
src=$(dirname "$0")/q6.comp
mkdir -p "$1"
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
"$tools/glslc" --target-env=vulkan1.1 -O "$src" -o "$tmp"
"$tools/spirv-val" --target-env vulkan1.1 "$tmp"
python3 - "$tmp" "$1/q6_spv.h" <<'PY'
import struct,sys,pathlib
data=pathlib.Path(sys.argv[1]).read_bytes()
words=struct.unpack('<%dI'%(len(data)//4),data)
with open(sys.argv[2],'w') as out:
    out.write('static constexpr uint32_t q6_spv[] = {\n')
    for i in range(0,len(words),8):
        out.write(''.join('0x%08xu,'%w for w in words[i:i+8])+'\n')
    out.write('};\n')
PY
