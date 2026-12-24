"""Aggregate rounded gain, edit and timing checks. No inference or raw test speech required."""
from pathlib import Path
import csv
root=Path(__file__).resolve().parent
def rows(file):
    with (root/file).open(encoding='utf-8') as f:
        return list(csv.DictReader(f,delimiter='\t'))
def summarize(records,base,candidate):
    old=sum(int(r[base])for r in records)
    new=sum(int(r[candidate])for r in records)
    n=sum(int(r['ref_chars'])for r in records)
    improved=sum(int(r[candidate])<int(r[base])for r in records)
    regressed=sum(int(r[candidate])>int(r[base])for r in records)
    print(candidate,len(records),n,old,new,round(100*(1-old/n),2),round(100*(1-new/n),2),improved,regressed)
    return old,new
b=rows('beam.tsv')
assert len(b)==141 and all(r['clip'][1]=='D'for r in b)
assert len(set(r['sha256_original_pcm']for r in b))==141
for k,v in (('w2b08',201),('w3b05',216),('w3b08',200)):
    assert summarize(b,'w2b05',k)==(214,v)
for source in ('soft.tsv','extreme.tsv'):
    print(source)
    soft=rows(source)
    assert len(soft)==32 and len(set(row['sha256_original_pcm']for row in soft))==32
    for category in ('D','V','DV'):
        group=[r for r in soft if r['clip'][1] in category]
        print(category)
        summarize(group,'old_edits','new_edits')
