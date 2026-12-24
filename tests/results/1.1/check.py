"""Recompute anonymous metrics for Hibiki 1.1 without the test recordings."""
from pathlib import Path
import subprocess, sys, csv
from collections import Counter
root=Path(__file__).resolve().parent
for group in ['asr','mt','zh']:
    subprocess.run([sys.executable,'-B',str(root/group/'check.py')],check=True)
def rows(path):
    with (root/path).open(encoding='utf8')as f:
        return list(csv.DictReader(f,delimiter='\t'))
clips={r['id']:r for r in rows('asr/detail.tsv')}
hashes={r[0]:r[1] for r in (l.split('\t') for l in (root/'asr/pcm-sha256.tsv').read_text().splitlines()[1:])}
scores={r['clip']:r['new'] for r in rows('zh/judgments.tsv')}
assert len(scores)==115
assert all(hashes[r['clip']]==r['sha256_pcm']for r in rows('zh/risks.tsv'))
for subset in ['3','4','34']:
    data=[k for k in scores if k[0] in subset]
    for exact in [True,False]:
        selection=[k for k in data if (int(clips[k]['edits'])==0)==exact]
        print('groups',subset,'zero edits'if exact else 'with edits',len(selection),Counter(scores[k]for k in selection))
