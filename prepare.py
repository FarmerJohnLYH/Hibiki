"""Import original model files from the distributed APK and pin every dependency."""
from pathlib import Path
import contextlib, argparse, hashlib, os, shutil, tempfile, urllib.request, zipfile
BASE = Path(__file__).resolve().parent
URL = {
 'libs/ort.aar':'https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.22.0/onnxruntime-android-1.22.0.aar',
 'assets/mt/ja-zh.gguf':'https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/resolve/02969629feae5b30a9c084179517a5de188f8862/Hy-MT3-1.8B-Q4_K_M.gguf',
}
for filename in ['encoder.onnx','encoder_weights.bin','decoder_step.onnx','decoder_joint.onnx',
                 'mel_window.f32','mel_filterbank.f32','vocab.json','config.json']:
    URL['assets/asr/'+filename]='https://huggingface.co/third-intelligence/Haas-ja-v1.5-ONNX/resolve/c456bae7792f550169e40c6141ce311f112795c7/Haas-ja-v1.5-int8/'+filename
for filename in ['encoder-epoch-99-avg-1.int8.onnx','decoder-epoch-99-avg-1.int8.onnx',
                 'joiner-epoch-99-avg-1.int8.onnx','tokens.txt']:
    URL['assets/english/'+filename]='https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-en-2023-06-26/resolve/11a70a47ec5fd969c17b8d0818681d222a147781/'+filename
def sha(p):
    with p.open('rb') as f:
        return hashlib.file_digest(f,'sha256').hexdigest()
def obtain(stream, target, expected):
    target.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory(dir=target.parent) as d:
        p=Path(d)/'part'
        with p.open('xb') as out:
            shutil.copyfileobj(stream,out,1024*1024)
        if sha(p)!=expected: raise SystemExit('Checksum failed for '+target.name)
        os.link(p,target)
def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument('apk',type=Path,nargs='?', help='Use a signed Hibiki 1.1.0 APK, or a compatible model donor. Each extracted file is pinned.')
    ap.add_argument('--local-libs',type=Path,help='Read dependencies here instead of downloading')
    args=ap.parse_args()
    with (zipfile.ZipFile(args.apk) if args.apk else contextlib.nullcontext()) as packaged:
        for line in (BASE/'inputs.sha256').read_text().splitlines():
            expected,name=line.split('  ',1)
            target=BASE/name
            if target.is_file():
                if sha(target)!=expected: raise SystemExit('Local input differs, kept unmodified: '+name)
            elif name.startswith('native/out/'):
                if packaged is None: raise SystemExit("First compile the native libraries as described in native/README.md.")
                with packaged.open(name.replace('native/out/', 'lib/')) as stream: obtain(stream,target,expected)
            elif packaged is not None and name.startswith(('assets/asr/','assets/english/','assets/mt/')):
                with packaged.open(name) as stream: obtain(stream,target,expected)
            elif name in URL:
                with ((args.local_libs/target.name).open('rb') if args.local_libs and name.startswith("libs/") else urllib.request.urlopen(URL[name],timeout=90)) as stream:
                    obtain(stream,target,expected)
            else: raise SystemExit('Missing tracked input '+name)
            print('OK',name)
if __name__=='__main__': main()
