"""Verify signed-release contents. Use apksigner separately for signatures."""
from pathlib import Path
from zipfile import ZipFile,ZIP_STORED,ZIP_DEFLATED
import sys,hashlib,struct
root=Path(__file__).resolve().parents[1]
with ZipFile(sys.argv[1]) as z, open(sys.argv[1],"rb") as binary:
    assert z.testzip() is None
    assert len(z.namelist())==len(set(z.namelist()))
    split='assets/mt/ja-zh.gguf' not in z.namelist()
    if split:
        assert Path(sys.argv[1]).stat().st_size < 100_000_000
        assert not any(k.startswith(('assets/asr/','assets/english/','assets/mt/')) for k in z.namelist())
    for p in (root/'assets').rglob('*'):
        if not p.is_file():continue
        key=p.relative_to(root).as_posix()
        if split and key.startswith(('assets/asr/','assets/english/','assets/mt/')):continue
        info=z.getinfo(key)
        compressed=key.startswith(('assets/english/','assets/asr/')) and info.file_size<100_000_000
        assert info.compress_type==(ZIP_DEFLATED if compressed else ZIP_STORED)
        with z.open(key) as f,p.open('rb') as local:
            assert hashlib.file_digest(f,'sha256').digest()==hashlib.file_digest(local,'sha256').digest()
    assert split or {k for k in z.namelist() if k.startswith('assets/english/')} == {
        'assets/english/'+n for n in ('tokens.txt','encoder-epoch-99-avg-1.int8.onnx',
        'decoder-epoch-99-avg-1.int8.onnx','joiner-epoch-99-avg-1.int8.onnx')}
    expected_asr = {'encoder.onnx','encoder_weights.bin','decoder_step.onnx','decoder_joint.onnx',
                    'config.json','mel_window.f32','mel_filterbank.f32','vocab.json'}
    assert split or {k for k in z.namelist() if k.startswith('assets/asr/')} == {'assets/asr/'+p for p in expected_asr}
    assert not any(k.startswith('assets/punct/') for k in z.namelist())
    assert Path(sys.argv[1]).stat().st_size < 2**31
    libs=set()
    for item in z.infolist():
        if item.filename.startswith('lib/'):libs.add(item.filename)
        if item.filename.endswith(('.so','.gguf')):
            assert item.compress_type==ZIP_STORED
            binary.seek(item.header_offset+26)
            a,b=struct.unpack('<HH',binary.read(4))
            binary.seek(a+b,1)
            offset=binary.tell()
            align=16384 if item.filename.endswith('.so') else 32
            assert offset%align==0
            if align==32:
                assert binary.read(4)==b'GGUF'
                print("GGUF_offset",offset)
            else:assert binary.read(4)==b'\x7fELF'
    assert libs=={'lib/'+abi+'/'+n for abi in ('arm64-v8a','x86_64') for n in ('libhibikimedia.so','libhibikimt.so','libonnxruntime.so','libonnxruntime4j_jni.so')}
    assert not any(n.lower().endswith(('.p12','.jks','.keystore','pass.txt')) for n in z.namelist())
print("Models, libraries, layout and integrity verified")
