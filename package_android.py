"""Build helpers for the specific resource-free AARs used by Hibiki."""
from pathlib import Path
import shutil
import struct
import sys
import zipfile

ABIS = ("arm64-v8a", "x86_64")
AARS = sorted(Path("libs").glob("*.aar"))
TMP = Path(sys.argv[2])


def check_elf(path, abi):
    """Check Android 16K LOAD segment alignment constraints on 64-bit native code."""
    with path.open("rb") as f:
        header = f.read(64)
        expected = {"arm64-v8a": 183, "x86_64": 62, "armeabi-v7a": 40}[abi]
        if header[:4] != b"\x7fELF" or struct.unpack_from("<H", header, 18)[0] != expected:
            raise ValueError(f"ELF architecture mismatch: {path}")
        if abi == "armeabi-v7a":
            return
        phoff = struct.unpack_from("<Q", header, 32)[0]
        size, count = struct.unpack_from("<HH", header, 54)
        for n in range(count):
            f.seek(phoff + size * n)
            kind, _, offset, addr, _, _, _, align = struct.unpack("<IIQQQQQQ", f.read(56))
            if kind == 1 and (align < 16384 or (offset - addr) % 16384):
                raise ValueError(f"Not a 16K compatible ELF: {path}")


def prepare():
    for i, aar in enumerate(AARS):
        with zipfile.ZipFile(aar) as src:
            for name in src.namelist():
                if name.endswith("/"):
                    continue
                parts = name.split("/")
                if any(p in ("", ".", "..") for p in parts):
                    raise ValueError(f"Invalid path in {aar}: {name}")
                if name == "classes.jar" or (name.startswith("libs/") and name.endswith(".jar")):
                    dest = TMP / "jars" / f"{i}-{parts[-1]}"
                elif len(parts) == 3 and parts[0] == "jni" and parts[1] in ABIS and name.endswith(".so"):
                    dest = TMP / "lib" / parts[1] / parts[2]
                elif parts[0] in ("res", "assets"):
                    raise ValueError(f"Unexpected AAR resources in {aar}; update build script.")
                else:
                    continue
                dest.parent.mkdir(parents=True, exist_ok=True)
                with src.open(name) as inf, dest.open("xb") as outf:
                    shutil.copyfileobj(inf, outf, 1024 * 1024)
    for abi in ABIS:
        native = TMP / "lib" / abi
        shutil.copyfile(Path("native/out") / abi / "libhibikimt.so", native / "libhibikimt.so")
        shutil.copyfile(Path("native/out") / abi / "libhibikimedia.so", native / "libhibikimedia.so")
        for so in ("libhibikimedia.so", "libhibikimt.so", "libonnxruntime.so", "libonnxruntime4j_jni.so"):
            check_elf(native / so, abi)


def assemble():
    # Only the GGUF needs to be mapped directly. Compress small speech assets.
    with zipfile.ZipFile(TMP / "base.apk", "a") as apk:
        entries = [(p, p.name) for p in sorted((TMP / "dex").glob("*.dex"))]
        entries += [(p, p.relative_to(TMP).as_posix()) for p in sorted((TMP / "lib").glob("*/*.so"))]
        entries += [(p, p.as_posix()) for p in sorted(Path("assets").rglob("*"))
                    if p.parts[1] not in ('asr','english','mt') and p.is_file() and not any(s.startswith(".") for s in p.parts)]
        for path, name in entries:
            info = zipfile.ZipInfo(name, (2000, 1, 1, 0, 0, 0))
            info.file_size = path.stat().st_size
            compress = (name.startswith(("assets/english/", "assets/asr/")) and info.file_size < 100_000_000)
            info.compress_type = zipfile.ZIP_DEFLATED if compress else zipfile.ZIP_STORED
            info.external_attr = 0o100644 << 16
            with path.open("rb") as src, apk.open(info, "w") as dest:
                shutil.copyfileobj(src, dest, 1024 * 1024)


{"prepare": prepare, "assemble": assemble}[sys.argv[1]]()
