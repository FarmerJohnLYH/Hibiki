"""Verify the released APK and compare it with two imports sequentially on the same CPU."""
import csv,hashlib,json,struct,subprocess,base64,zipfile
from pathlib import Path
from run import HERE,fetch,read_cases,score

def digest(p):
    with p.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()

def main():
    tmp=Path('out/translation/comparison')
    tmp.mkdir(parents=True,exist_ok=True)
    apk=tmp/'Hibiki-1.1.0.apk'
    if not apk.exists():
        fetch('https://github.com/FarmerJohnLYH/Hibiki/releases/download/v1.1.0/'+apk.name,apk)
    checksum=digest(apk)
    assert checksum=='f9f6f05c102bf04758a69e42b0f69254c5e9a26cf9e2b93349f26af20b6d4d45'
    with zipfile.ZipFile(apk) as z, apk.open('rb') as f:
        info=z.getinfo('assets/mt/ja-zh.gguf')
        assert info.compress_type==zipfile.ZIP_STORED
        f.seek(info.header_offset+26)
        offset=f.tell()+4+sum(struct.unpack('<HH',f.read(4)))
        assert offset==779360064 and offset%32==0 and info.file_size==1348432160
        with z.open(info) as data: inner=hashlib.file_digest(data,'sha256').hexdigest()
    assert inner=='bae6e591103654ff43ef0de7d1492f6e6df1f955505f6bb2cc52e86fc399a942'
    print('Verified release',checksum,'embedded GGUF',offset,inner,flush=True)
    src=Path('src/app/hibiki')
    models=(src/'Models.java').read_text()
    gate=models[models.index('static boolean passes('):models.index('interface Factory')]
    pattern=next(l for l in models.splitlines() if 'Pattern KANA=' in l)
    source=(HERE/'TranslationBench.java').read_text()
    source=source.replace('new NativeMt(args[0],0L,3)','new NativeMt(args[0],Long.parseLong(args[3]),3)')
    # Reuse the exact acceptance checks from the app, after the timed cases.
    source=source.replace('import java.io.File;', 'import java.io.File;\nimport java.util.regex.Pattern;')
    source=source.replace('public static void main',pattern+'\n'+gate+'\npublic static void main')
    idx=source.rindex('        }\n    }\n}')
    source=source[:idx]+'''
            boolean ja=passes(mt.translate("猫が好きです。")) && negation(mt.translate("明日は雨が降りません。"));
            boolean en=passes(mt.translateEnglish("I like cats.")) && negation(mt.translateEnglish("It will not rain tomorrow."));
            System.out.println("GATES "+ja+" "+en);
'''+source[idx:]
    (tmp/'TranslationBench.java').write_text(source)
    subprocess.run(['javac','-encoding','UTF-8','-d',str(tmp),*[str(src/(n+'.java'))
         for n in ['Mt','Gguf','NativeMt']],str(tmp/'TranslationBench.java')],check=True)
    result={'apk':checksum,'offset':offset,'inner':inner,
        'cpu':next(s.split(':',1)[1].strip() for s in Path('/proc/cpuinfo').read_text().splitlines() if s.startswith('model name')),
        'models':{}}
    models={k:(r,f) for k,r,f in [x.split() for x in (HERE/'models.txt').read_text().splitlines()]}
    pins=json.loads((HERE/'comparison-pins.json').read_text())
    for code in ('hy3app','hy2','sakura-small'):
        path=apk
        if code!='hy3app':
            repo,name=models[code]
            path=tmp/(code+'.gguf')
            if not path.exists():
                fetch('https://huggingface.co/'+repo+'/resolve/'+pins[code]['revision']+'/'+name,path)
            assert digest(path)==pins[code]['sha256']
        mode='builtin' if code=='hy3app' else 'external'
        cmd=['java','-Xmx512m','-Djava.library.path=native/out/linux','-cp',str(tmp),
             'app.hibiki.TranslationBench',str(path),str(HERE/'cases.tsv'),mode,str(offset)]
        lines=subprocess.check_output(cmd,timeout=650,text=True).splitlines()
        assert lines[0].startswith('LOAD\t') and lines[-1].startswith('GATES ')
        rows=[l.split('\t',3) for l in lines[1:-1]]
        report=dict(rows=rows,load=float(lines[0].split()[1]),gates=lines[-1].split()[1:],metrics=score(rows,read_cases()))
        result['models'][code]=report
        print('CHECK',code,report['gates'],report['metrics'],flush=True)
    raw=json.dumps(result,ensure_ascii=False,indent=1).encode()+b'\n'
    (tmp/'comparison.json').write_bytes(raw)
    b=base64.b64encode(raw).decode()
    for i in range(0,len(b),3000):print('RESULT64',b[i:i+3000])

if __name__=='__main__':main()
