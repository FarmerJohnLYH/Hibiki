"""Verify the recorded A/B/C counts and identify changed outputs. No model is required."""
import csv, collections
from pathlib import Path
root=Path(__file__).resolve().parent
def read(f):
    with open(root/f,encoding='utf8') as stream:
        return list(csv.DictReader(stream,delimiter='\t'))
items=read('text-regression.tsv')
assert len(items)==len({r['id']for r in items})==100
for r in items:
    assert int(r['replayed'])==(r['first_sha256']!=r['final_sha256'])
    if r['replayed']=='0':assert r['first_grade']==r['final_grade']
for col,count in [('first_grade',[81,14,5]),('final_grade',[84,12,4])]:
    stats=collections.Counter(r[col]for r in items)
    assert [stats[k]for k in 'ABC']==count
    print(col,*count)
print('JA100 changes',*[r['id'] for r in items if r['replayed']=='1'])
cases=read('challenges.tsv')
assert len(cases)==len({row['case']for row in cases})==44
for r in cases:assert int(r['retried'])==(r['baseline_zh']!=r['review_zh'])
print('44 challenge changes',*[r['case'] for r in cases if r['retried']=='1'])
