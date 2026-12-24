"""Check that the version mapping reproduces the blind grades. No raw speech or translations required."""
from pathlib import Path
from hashlib import sha256
from summary import read,render,check
import sys
root=Path(__file__).resolve().parent
def verify(path,digest):
 assert sha256(path.read_bytes()).hexdigest()==digest,path
def decode():
 for l in (root/'commitment.sha256').read_text().splitlines():
  h,f=l.split('  ');verify(root/f,h)
 for l in (root/'frozen.sha256').read_text().splitlines():
  h,f=l.split('  ')
  if f.startswith('public/'):verify(root/Path(f).name,h)
 assert len(read('risks.tsv'))==115
 mapping={x['clip']:x['new_side'] for x in read('mapping.tsv')}
 assert set(mapping).issubset({x['clip']for x in read('risks.tsv')})
 assert len(mapping)==len(read('mapping.tsv'))
 out=[['clip','old','new','old_note','new_note','identical']]
 for group in sorted({k[:2]for k in mapping}):
  locked=(root/('blind-'+group+'.sha256')).read_text().splitlines()
  for l in locked:
   h,f=l.split('  ')
   if not f.startswith('private-'):verify(root/f,h)
  for row in read('grades-'+group+'.tsv'):
   k=row['clip']
   side=mapping[k]
   assert side in ('right','left') and k.startswith(group)
   old='left' if side=='right'else 'right'
   out.append([k,row[old],row[side],row[old+'_note'],row[side+'_note'],row['identical']])
 assert len(out)==len(mapping)+1
 path=root/'judgments.tsv'
 if sys.argv[1:]==['--write']:path.write_text(render(out),encoding='utf8')
 assert path.read_text(encoding='utf8')==render(out)
if __name__=='__main__':decode();check()
