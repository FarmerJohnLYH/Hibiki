from pathlib import Path
import csv
base=Path(__file__).resolve().parent
def read(name):
 with (base/name).open(encoding='utf8')as f:return list(csv.DictReader(f,delimiter='\t'))
data=read('detail.tsv'); groups=read('groups.tsv'); clips=read('pcm-sha256.tsv')
assert len(data)==len(clips)==320
assert len({r['id']for r in data})==320
assert {r['id']for r in data}=={r['id']for r in clips}
for row in data:
 assert int(row['overlaps'])==int(row['bad'])==0
 assert int(row['edits'])>=0 and int(row['samples'])>=1
 assert int(row['empty']) in (0,1)
for r in groups:
 k=r['group']
 if k[:1].isdigit():
  chars=k.rstrip('DV');cat=k[len(chars):]
  rows=[x for x in data if x['id'][0]in chars and x['id'][1] in (cat or 'DV')]
 else:
  rows=[x for x in data if x['id'].startswith(k)]
 def total(field):return sum(int(x[field]) for x in rows)
 assert len(rows)==int(r['clips']) and sum(int(x['edits'])==0 for x in rows)==int(r['exact'])
 for field in ('n','edits','empty','cues','bad','overlaps','caption_lt250ms','caption_gt7s'):
  assert total(field)==int(r[field]),(k,field)
 assert abs(total('samples')/16000-float(r['audio_s']))<=.000001
 assert total('elapsed_ms')==int(r['wall_ms'])
 assert abs(16*total('elapsed_ms')/total('samples')-float(r['RTF']))<=.000001
 if total('n')>0:
  assert abs((1-total('edits')/total('n'))*100-float(r['accuracy_pct']))<=.00001
 else:assert r['accuracy_pct']=='-'
print('PASS',len(data),'recordings and',len(groups),'groups')
