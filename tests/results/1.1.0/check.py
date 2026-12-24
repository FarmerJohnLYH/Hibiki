"""Recheck the public aggregates and input fingerprints. Does not load audio or weights."""
from pathlib import Path
import csv, hashlib, subprocess,sys
root=Path(__file__).resolve().parent
project=root.parents[2]
for target in ('ja-asr','ja-zh','en'):
    subprocess.run([sys.executable,'-B',str(root/target/'check.py')],check=True)
for entry in (root/'en/engines.sha256').read_text().splitlines():
    digest,path=entry.split('  ',1)
    assert hashlib.sha256((project/path).read_bytes()).hexdigest()==digest,path
def table(path):
    with path.open(encoding='utf-8') as f:return list(csv.DictReader(f,delimiter='\t'))
data=table(root/'en/beam-detail.tsv')
assert len(data)==60 and sum(int(r['edits'])for r in data)==23
assert sum(int(r['ref_words'])for r in data)==906
print('ASR, translation and English engine checks passed')
