"""Recompute the paired Japanese MT delta under the original 1.1 ASR inputs."""
from pathlib import Path
from collections import Counter
import csv,hashlib
p=Path(__file__).resolve().parent
def read(name):
    with (p/name).open(encoding='utf8')as f:return list(csv.DictReader(f,delimiter='\t'))
for line in (p/'manifest.sha256').read_text().splitlines():
    h,f=line.split('  ')
    assert hashlib.sha256((p/f).read_bytes()).hexdigest()==h
baseline={r['clip']:r['grade']for r in read('baseline.tsv')}
mapping={r['clip']:r['new_side']for r in read('mapping.tsv')}
translations=read('translations.tsv')
assert len(translations)==155 and len(baseline)==115
assert {r['clip'] for r in translations}==set(baseline)
changed={r['clip'] for r in translations if r['old_sha256']!=r['new_sha256']}
assert len(changed)==9 and changed==set(mapping)
assert sum(int(r['replay'])for r in translations)==11
assert all(r['replay']=='1' or r['old_sha256']==r['new_sha256']for r in translations)
new=dict(baseline)
judged=read('grades.tsv')
assert {r['clip']for r in judged}==changed
for row in judged:
    k=row['clip']
    other={'left':'right','right':'left'}[mapping[k]]
    assert row[other]==baseline[k]
    new[k]=row[mapping[k]]
for group in ['3','4','D','V','']:
    ids=[k for k in baseline if group in k[:2]]
    print(group or 'all',len(ids),'old',Counter(baseline[k] for k in ids),'new',Counter(new[k]for k in ids))
assert Counter(baseline.values())==dict(A=69,B=37,C=9)
assert Counter(new.values())==dict(A=73,B=35,C=7)
xx=read('challenges.tsv')
assert len(xx)==20 and sum(int(r['replayed'])for r in xx)==6
assert all(r['replayed']=='1' or r['first']==r['final'] for r in xx)
print('PASS')
