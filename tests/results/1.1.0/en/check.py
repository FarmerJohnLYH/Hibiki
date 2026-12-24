from pathlib import Path
import csv,sys,subprocess
from collections import Counter
import hashlib
base=Path(__file__).resolve().parent
def table(name):
 with (base/name).open(encoding='utf-8') as f:return list(csv.DictReader(f,delimiter='\t'))
def load(name):
 return {r['id']:r for r in table(name)}
def digest(path):
 return hashlib.sha256((base/path).read_bytes()).hexdigest()
refs=load('manifest.tsv'); extras=load('mtmanifest.tsv')
assert len(refs)==60 and len(extras)==20
for a,n in [(refs,6),(extras,10)]:
 assert len(a)==len({r['utterance']for r in a.values()})==len({r['pcm_sha256']for r in a.values()})
 counts=Counter(r['utterance'].split('-')[0]for r in a.values())
 assert set(counts.values())=={n}
 assert Counter(r['split']for r in a.values())=={'test-clean':len(a)//2,'test-other':len(a)//2}
assert not {r['utterance'].split('-')[0]for r in refs.values()}&{r['utterance'].split('-')[0]for r in extras.values()}
for name in ['large','small','ctc','final60']:
 subprocess.run([sys.executable,'-B',str(base/'score.py'),str(base/name)],check=True)
 data=(base/(name+'-time.log')).read_text().splitlines()
 assert len(data)==62
 seq=0; elapsed=0; cues=0
 for line in data[1:-1]:
  i,d,n,ms=line.split('\t')
  assert refs[i]['samples']==d and int(n)>0
  seq+=int(d)
  elapsed+=float(ms)
  cues+=int(n)
 assert len(set(t.split('\t')[0]for t in data[1:-1]))==60
 assert abs(seq/16000-324.485)<1e-6
 assert abs(float(data[-1].split()[-1])-(elapsed/1000)/(seq/16000))<.0001
 print(name,'cues',cues,'seconds',round(elapsed/1000,3),'RTF',round(elapsed/1000/(seq/16000),4))
if (base/'blind.tsv').exists():
 grade=load('blind.tsv');mapping=load('mapping.tsv')
 assert set(grade)==set(mapping)==set(extras)
 for target in ['speech','reference']:
  counts=Counter()
  for i,r in grade.items():
   side=mapping[i]['speech_side']
   assert side in ('left','right')
   if target=='reference':side='right' if side=='left'else 'left'
   assert r[side] in ('A','B','C')
   counts[r[side]]+=1
  print(target,dict(counts))
 print('speech cues',sum(int(r['srt_cues'])for r in mapping.values()))
 for line in (base/'blind.sha256').read_text().splitlines():
  h,f=line.split('  ')
  if f in ('blind.tsv','mtselection.sha256','translation-protocol.md'):assert digest(f)==h
d=table('mt-recognition.tsv')
assert len(d)==20 and {r['clip']for r in d}==set(extras)
assert [sum(int(r[f])for r in d)for f in ['ref_words','greedy_edits','beam_edits','same_norm']]==[229,12,12,19]
dialogue=load('dialogue.tsv');actual=load('dialogue-output.tsv')
assert len(dialogue)==15 and set(dialogue)==set(actual)
assert digest('dialogue.tsv')==(base/'dialogue.sha256').read_text().split(' ')[0]
print('modern text',dict(Counter(x['grade'] for x in actual.values())))
if (base/'diff.tsv').exists():
 grade=load('diff.tsv');mapping=load('diff-mapping.tsv')
 assert set(grade)==set(mapping)==set(extras)
 scores=Counter(); pairs=Counter()
 for i,r in grade.items():
  side=mapping[i]['final_side']
  assert side in ('left','right')
  assert mapping[i]['initial_sha256']==load('mapping.tsv')[i]['speech_zh_sha256']
  older=r['right' if side=='left'else 'left'];final=r[side]
  assert older in ('A','B','C') and final in ('A','B','C')
  if mapping[i]['identical']=='1':
   assert older==final and mapping[i]['initial_sha256']==mapping[i]['final_sha256']
  scores[final]+=1;pairs[(older,final)]+=1
 print('initial paired',dict(Counter(grade[i]['right' if r['final_side']=='left'else 'left'] for i,r in mapping.items())))
 print('final paired',dict(scores),'pairs',dict(pairs))
 print('final cues',sum(int(r['final_cues'])for r in mapping.values()))
 for line in (base/'diff.sha256').read_text().splitlines():
  h,f=line.split('  ')
  if f in ('diff.tsv','diff-mapping.tsv'):assert digest(f)==h
a=load('final20.tsv')
assert set(a)==set(extras)
assert [sum(int(r[f])for r in a.values())for f in ['ref_words','edits','input_cues','fallback']]==[229,12,20,0]
