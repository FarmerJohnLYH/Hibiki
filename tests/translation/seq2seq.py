"""Optional independent research baselines. These are NOT loadable by the GGUF importer."""
from run import HERE,read_cases,score,fetch
import hashlib,json,base64,sys,time
from pathlib import Path
import torch
from transformers import AutoModelForSeq2SeqLM,AutoTokenizer

def test(code):
    repo=dict(x.split() for x in (HERE/'seq2seq.txt').read_text().splitlines())[code]
    folder=Path('out/translation')/code
    folder.mkdir(parents=True,exist_ok=True)
    path=folder/'model'
    path.mkdir(exist_ok=True)
    locked=HERE/'results'/f'{code}.json'
    old=json.loads(locked.read_text()) if locked.exists() else {}
    rev=old.get('revision','main')
    fetch(f'https://huggingface.co/api/models/{repo}/revision/{rev}?blobs=true',folder/'info.json')
    info=json.loads((folder/'info.json').read_text())
    rev=info['sha']
    names={s['rfilename']:s for s in info['siblings']}
    weights='model.safetensors' if 'model.safetensors' in names else 'pytorch_model.bin'
    hashes={}
    for name in [weights,'config.json','generation_config.json','sentencepiece.bpe.model',
                 'tokenizer.json','tokenizer_config.json','special_tokens_map.json',
                 'source.spm','target.spm','vocab.json','added_tokens.json']:
        if name not in names:continue
        f=path/name
        if not f.is_file():
            fetch(f'https://huggingface.co/{repo}/resolve/{rev}/{name}',f)
        with f.open('rb') as fp:
            hashes[name]=hashlib.file_digest(fp,'sha256').hexdigest()
        expected=old.get('hashes',{}).get(name,names[name].get('lfs',{}).get('sha256'))
        assert not expected or hashes[name]==expected
    torch.set_num_threads(3)
    torch.set_num_interop_threads(1)
    torch.manual_seed(0)
    t=time.perf_counter()
    tok=AutoTokenizer.from_pretrained(path,local_files_only=True,trust_remote_code=False)
    model=AutoModelForSeq2SeqLM.from_pretrained(path,local_files_only=True,trust_remote_code=False,weights_only=True)
    model.eval()
    duration=time.perf_counter()-t
    @torch.inference_mode()
    def translate(s,lang):
        opts={}
        if code.startswith('nllb'):
            tok.src_lang={'ja':'jpn_Jpan','en':'eng_Latn'}[lang]
            opts['forced_bos_token_id']=tok.convert_tokens_to_ids('zho_Hans')
        if code.startswith('m2m'):
            tok.src_lang=lang
            opts['forced_bos_token_id']=tok.get_lang_id('zh')
        t=tok(s,return_tensors='pt')
        out=model.generate(**t,**opts,max_new_tokens=120,num_beams=1,do_sample=False)
        return tok.batch_decode(out,skip_special_tokens=True)[0].strip()
    if code!='opus-en': translate("今日はここまでにしよう。","ja")
    translate("It's a nice day today.","en")
    cases=read_cases()
    rows=[]
    for i,c in enumerate(cases,1):
        for lang in (['ja','en'] if i%2 else ['en','ja']):
            if code=='opus-en' and lang=='ja':continue
            t=time.perf_counter()
            z=translate(c[lang],lang)
            rows.append([c['id'],lang,'%.6f'%(time.perf_counter()-t),z])
    result=dict(code=code,revision=rev,mode='transformers',sha256=hashes[weights],hashes=hashes,
        bytes=(path/weights).stat().st_size,load=round(duration,4),
        cpu=next(s.split(':',1)[1].strip() for s in Path('/proc/cpuinfo').read_text().splitlines() if s.startswith('model name')),
        inputs=hashlib.sha256((HERE/'cases.tsv').read_bytes()).hexdigest(),metrics=score(rows,cases),rows=rows)
    raw=json.dumps(result,ensure_ascii=False,indent=1).encode()+b'\n'
    (folder/'result.json').write_bytes(raw)
    print('METRICS',result['metrics'])
    blob=base64.b64encode(raw).decode()
    for i in range(0,len(blob),3000):print('RESULT64',blob[i:i+3000])

if __name__=='__main__':test(sys.argv[1])
