"""Build deterministic model packs from verified inputs."""
import hashlib, shutil, zipfile
from pathlib import Path
out=Path('out')
out.mkdir(exist_ok=True)
for (folder,names),lang in zip([["asr",["vocab.json","decoder_step.onnx","decoder_joint.onnx","encoder_weights.bin","mel_window.f32","encoder.onnx","config.json","mel_filterbank.f32"]],["english",["decoder-epoch-99-avg-1.int8.onnx","encoder-epoch-99-avg-1.int8.onnx","joiner-epoch-99-avg-1.int8.onnx","tokens.txt"]]],['ja','en']):
    with zipfile.ZipFile(out/f'ASR-{lang}.zip','w') as z:
        for name in names:
            with (Path('assets')/folder/name).open('rb') as src,z.open(zipfile.ZipInfo(name),'w') as dst:
                shutil.copyfileobj(src,dst,262144)
shutil.copyfile('assets/mt/ja-zh.gguf',out/'Hy-MT3.gguf')
