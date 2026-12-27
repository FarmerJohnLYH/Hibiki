"""Verify both Android runtime builds after stripping. Uses GNU readelf."""
from pathlib import Path
import hashlib
import re
import struct
import subprocess
import sys

def validate(path, machine):
    data = path.read_bytes()
    if data[:6] != b"\x7fELF\x02\x01" or struct.unpack_from("<H", data, 18)[0] != machine:
        raise ValueError(f"Unsupported ABI {path}")
    phoff, = struct.unpack_from("<Q", data, 32)
    size, count = struct.unpack_from("<HH", data, 54)
    loads = []
    for index in range(count):
        ptype, flags, offset, addr, _, _, _, align = struct.unpack_from("<IIQQQQQQ", data, phoff + index * size)
        if ptype == 1:
            if align < 16384 or (offset - addr) % 16384 or flags & 3 == 3:
                raise ValueError(f"Unsafe or unaligned LOAD for {path}")
            loads.append(align)
    if not loads:
        raise ValueError("Missing LOAD")
    deps = subprocess.check_output(["readelf", "-dW", path], text=True)
    libs = set(re.findall(r"\(NEEDED\).*?\[([^]]+)\]", deps))
    allowed={"libc.so", "libm.so", "liblog.so", "libdl.so", "libandroid.so"}
    if machine==183:
        allowed.add("libvulkan.so")
        if "libvulkan.so" not in libs: raise ValueError("Missing ARM Vulkan backend")
    if not libs or libs - allowed:
        raise ValueError(f"Unexpected runtime dependency {libs}")
    symbols = subprocess.check_output(["readelf", "--dyn-syms", "-W", path], text=True)
    public = set(re.findall(r"Java_app_hibiki_NativeMt_(\w+)", symbols))
    if public != {"open", "openExternal", "generate", "generateBatch", "cancel", "close"}:
        raise ValueError(f"Incorrect JNI symbols {public}")
    print(f"{path.parent.name} {len(data)} B, LOAD {loads}, dependencies {sorted(libs)}, JNI {sorted(public)}")
    print(hashlib.sha256(data).hexdigest(), path.name)
if __name__ == "__main__":
    root = Path(sys.argv[1] if len(sys.argv) > 1 else "out")
    for abi in sys.argv[2:] or ["arm64-v8a", "x86_64"]:
        machine = {"arm64-v8a": 183, "x86_64": 62}[abi]
        validate(root / abi / "libhibikimt.so", machine)
