"""Score the Android app's translation entry points under Linux. Run from repo root."""
import base64, csv, hashlib, json, math, os, platform, statistics, subprocess, sys
from pathlib import Path
from sacrebleu.metrics import CHRF
HERE=Path(__file__).resolve().parent

def score(rows,cases):
    result={}
    for lang in ('ja','en'):
        lines=[r for r in rows if r[1]==lang]
        if not lines:continue
        assert [r[0] for r in lines]==[c['id'] for c in cases]
        predictions=[r[3] if r[3] and '[英]' not in r[3] and '[日]' not in r[3] else '' for r in lines]
        seconds=[float(r[2]) for r in lines]
        refs=[[c[k] for c in cases] for k in ('zh1','zh2')]
        result[lang]=dict(chrf=round(CHRF().corpus_score(predictions,refs).score,3),
                          mean=round(statistics.mean(seconds),4),total=round(sum(seconds),4),
                          p95=sorted(seconds)[math.ceil(len(lines)*.95)-1],
                          fallback=predictions.count(''))
    return result

def data(path):
    return list(csv.DictReader(path.open(encoding='utf8'),delimiter='\t'))

def read_cases():
    cases=data(HERE/'cases.tsv')
    assert len(cases)==32 and len(set(c['id'] for c in cases))==32
    assert all(c['zh2'] and None not in c for c in cases)
    return cases

def fetch(url,out):
    subprocess.run(['curl','--proto','=https','--proto-redir','=https','-fLsS','--retry','3',
        '--connect-timeout','25','--max-time','360','-o',str(out),url],check=True)

def main(code):
    models={k:(r,f) for k,r,f in [x.split() for x in (HERE/'models.txt').read_text().splitlines()]}
    repo,name=models[code]
    out=Path('out/translation')/code
    out.mkdir(parents=True,exist_ok=True)
    lock=HERE/'results'/f'{code}.json'
    pinned=json.loads(lock.read_text()) if lock.exists() else {}
    revision=pinned.get('revision','main')
    expected=pinned.get('sha256')
    if revision=='main':
        try:
            fetch('https://huggingface.co/api/models/'+repo+'?blobs=true',out/'model.json')
            meta=json.loads((out/'model.json').read_text())
            item=next(i for i in meta['siblings'] if i['rfilename']==name)
            revision=meta['sha']
            expected=expected or item.get('lfs',{}).get('sha256')
        except (subprocess.CalledProcessError,ValueError,KeyError,StopIteration):
            print('Metadata unavailable, falling back to the named file')
    if code in ('hy3app','hy3'):
        revision='02969629feae5b30a9c084179517a5de188f8862'
        expected='bae6e591103654ff43ef0de7d1492f6e6df1f955505f6bb2cc52e86fc399a942'
    weights=out/'model.gguf'
    if not weights.exists():
        part=weights.with_suffix('.part')
        fetch(f'https://huggingface.co/{repo}/resolve/{revision}/{name}',part)
        part.replace(weights)
    with weights.open('rb') as f:
        digest=hashlib.file_digest(f,'sha256').hexdigest()
    assert not expected or digest==expected,(digest,expected)
    print('WEIGHTS',code,revision,digest,weights.stat().st_size,flush=True)
    src=Path('src/app/hibiki')
    classes=out/'classes'
    subprocess.run(['javac','-encoding','UTF-8','-d',str(classes),
        *[str(src/(n+'.java')) for n in ['Mt','Gguf','NativeMt']],str(HERE/'TranslationBench.java')],check=True)
    mode='builtin' if code=='hy3app' else 'external'
    with (out/'run.tsv').open('w') as dest:
        subprocess.run(['java','-Xmx512m','-Djava.library.path=native/out/linux','-cp',str(classes),
             'app.hibiki.TranslationBench',str(weights),str(HERE/'cases.tsv'),mode],
             check=True,timeout=1200,stdout=dest)
    lines=(out/'run.tsv').read_text().splitlines()
    rows=[v.split('\t',3) for v in lines[1:]]
    assert lines[0].startswith('LOAD\t')
    result=dict(code=code,mode=mode,revision=revision,sha256=digest,bytes=weights.stat().st_size,
        load=float(lines[0].split()[1]),cpu=next((s.split(':',1)[1].strip() for s in
        Path('/proc/cpuinfo').read_text().splitlines() if s.startswith('model name')),platform.machine()),
        inputs=hashlib.sha256((HERE/'cases.tsv').read_bytes()).hexdigest(),
        metrics=score(rows,read_cases()),rows=rows)
    encoded=json.dumps(result,ensure_ascii=False,indent=1).encode()+b'\n'
    (out/'result.json').write_bytes(encoded)
    print('METRICS',result['metrics'])
    blob=base64.b64encode(encoded).decode()
    for i in range(0,len(blob),3000):
        print('RESULT64',blob[i:i+3000])

if __name__=='__main__':
    main(sys.argv[1])
