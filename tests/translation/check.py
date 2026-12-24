"""Recompute both reference-based and blinded comparisons from the frozen outputs."""
from collections import Counter,defaultdict
from pathlib import Path
from run import data,HERE,score,read_cases
import csv,json,hashlib

def check():
    cases=read_cases()
    ordered=[(c['id'],l) for i,c in enumerate(cases) for l in (['en','ja'] if i%2 else ['ja','en'])]
    inputs=hashlib.sha256((HERE/'cases.tsv').read_bytes()).hexdigest()
    outputs={}
    records={}
    for file in sorted((HERE/'results').glob('*.json')):
        obj=json.loads(file.read_text())
        code=obj['code']
        assert code==file.stem and obj['inputs']==inputs
        rows=obj['rows']
        assert [(r[0],r[1]) for r in rows]==[p for p in ordered if code!='opus-en' or p[1]=='en']
        assert all(0<float(r[2]) for r in rows)
        assert score(rows,cases)==obj['metrics'],code
        assert len(obj['sha256'])==64 and len(obj['revision'])==40
        outputs[code]={(i,l):s for i,l,t,s in rows}
        records[code]=obj
    total=0
    grades=defaultdict(Counter)
    for prefix in ('','extra-','large-'):
        base=HERE/'blind'
        mapping=data(base/(prefix+'mapping.tsv'))
        judge=data(base/(prefix+'grades.tsv'))
        assert len(mapping)==len(judge)==64
        assert {(r['id'],r['lang']) for r in judge}==set(ordered)
        shown={}
        for l in ('ja','en'):
            blind=data(base/(prefix+l+'.tsv'))
            assert len(blind)==32
            for r,c in zip(blind,cases):
                assert c['id']==r['id'] and r['source']==c[l]
                shown[(r['id'],l)]=r
        for m,g in zip(mapping,judge):
            k=m['id'],m['lang']
            assert k==(g['id'],g['lang'])
            letters='ABCD' if prefix else 'ABCDEF'
            assert len({m[a] for a in letters})==len(letters)
            for reviewer in ('judge1','judge2'):
                labels=g[reviewer]
                assert len(labels)==len(letters) and set(labels)<=set('ABC')
                repeat={}
                for a,label in zip(letters,labels):
                    code=m[a]
                    text=outputs[code][k]
                    assert text==shown[k][a],(code,k)
                    assert repeat.setdefault(text,label)==label
                    grades[(code,k[1])][label]+=1
                    total+=1
    assert total==1792
    for key,v in grades.items():assert sum(v.values())==64,key
    print('code\tlang\tchrF\tmean_s\tp95_s\tvotes_ABC\tsemantic')
    for code,obj in records.items():
        for lang,metric in obj['metrics'].items():
            v=grades.get((code,lang))
            votes='/'.join(str(v[t]) for t in 'ABC') if v else '-'
            quality=f"{(v['A']+.5*v['B'])*100/64:.2f}" if v else '-'
            print(code,lang,metric['chrf'],metric['mean'],metric['p95'],votes,quality,sep='\t')
    print('Verified',len(records),'configurations,',sum(len(r['rows']) for r in records.values()),'translations,',total,'ratings')
    report=HERE/'comparison.json'
    assert report.is_file()
    if report.is_file():
        same=json.loads(report.read_text())
        assert same['inner']==records['hy3app']['sha256']
        for code,obj in same['models'].items():
            assert [(r[0],r[1]) for r in obj['rows']]==ordered
            assert score(obj['rows'],cases)==obj['metrics']
            changed=sum(outputs[code][(i,l)]!=s for i,l,t,s in obj['rows'])
            print('Same host',code,'trials',obj['gates'],'different strings',changed,obj['metrics'])
            assert not changed and obj['gates']==['true','true']
    # Verify that all reported numbers were transcribed from the saved runs.
    from decimal import Decimal, ROUND_HALF_UP
    def fmt(x):
        return str(Decimal(float(x)).quantize(Decimal('0.01'),rounding=ROUND_HALF_UP))
    full=(HERE/'RESULTS.md').read_text().splitlines()
    docs=(HERE.parents[1]/'README.md').read_text().splitlines()
    for code,obj in records.items():
        row,=[l for l in full if f'](results/{code}.json)' in l]
        name=row.split('[')[1].split(']')[0]
        fields=[t.strip() for t in row.split('|')[1:-1]]
        assert fields[2]==fmt(obj['load']),code
        for idx,lang in enumerate(('ja','en')):
            k=3+2*idx
            if lang not in obj['metrics']:
                assert fields[k:k+2]==['—','—']
                continue
            m=obj['metrics'][lang]
            assert fields[k]==fmt(m['chrf']),(code,k)
            assert fields[k+1]==' / '.join(fmt(m[x]) for x in ['total','mean','p95']),code
            if (code,lang) in grades:
                g=grades[(code,lang)]
                semantic=fmt(100*(g['A']+.5*g['B'])/64)
                votes='/'.join(str(g[t]) for t in 'ABC')
                detail,=[l for l in full if l.startswith('| '+name+' |')]
                assert [s.strip() for s in detail.split('|')[2+2*idx:4+2*idx]]==[votes,semantic]
                if code in same['models']:
                    front,=[l for l in docs if l.startswith('| '+name+' |')]
                    v=same['models'][code]['metrics'][lang]
                    assert [s.strip() for s in front.split('|')[2+3*idx:5+3*idx]]==[semantic,fmt(v['chrf']),fmt(v['mean'])]
    print('All benchmark tables checked')
    return records

if __name__=='__main__':check()
