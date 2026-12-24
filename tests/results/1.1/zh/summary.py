"""Reproduce paired comparisons using the anonymised decoded grades and only the Python standard library."""
from collections import Counter
from pathlib import Path
from math import comb
import csv,sys,io
root=Path(__file__).resolve().parent
def read(name):
 with open(root/name,encoding='utf8')as r:return list(csv.DictReader(r,delimiter='\t'))
def render(table):return ''.join('\t'.join(str(x) for x in row)+'\n'for row in table)
def pair_stats(v):
 better=sum(x['new']<x['old']for x in v)
 worse=sum(x['new']>x['old']for x in v)
 n=better+worse
 p=min(1,2*sum(comb(n,i)for i in range(min(better,worse)+1))/2**n)
 return [better,worse,len(v)-n,f'{p:.6f}']
def check():
 rr={x['clip']:x['risk']for x in read('risks.tsv')}
 s=read('judgments.tsv');groups=sorted({x['clip'][0]for x in s})
 assert len(s)==len({v['clip']for v in s})and {x['clip']for x in s}=={x for x in rr if x[0]in groups}
 assert all(x['old']in ('A','B','C')and x['new']in ('A','B','C')for x in s)
 assert all(x['identical']=='0' or (x['old']==x['new']and x['old_note']==x['new_note'])for x in s)
 summary=[['group','n','version','A','B','C','A_pct','B_pct','C_pct','reference_pass']]
 pairs=[['group','n','improved','regressed','level_equal','sign_p_two_sided','same_output','C_fixed','C_added','A_gained','A_lost']]
 trans=[['group','old','new','n']]
 risk=[['group','tag','n','old_A','new_A','old_C','new_C']]
 for k in groups+([''.join(groups)]if len(groups)>1 else []):
  for style in ('','D','V'):
   sub=[v for v in s if v['clip'][0] in k and style in v['clip']]
   group=k+style;n=len(sub)
   for ver in ['old','new']:
    cnt=Counter(v[ver] for v in sub)
    assert sum(cnt.values())==n
    passes=int(10*cnt['A']>=7*n and 10*cnt['C']<=n) if not style and len(k)==1 else '-'
    summary.append([group,n,ver,*[cnt[c] for c in 'ABC'],*[f'{100*cnt[c]/n:.2f}' for c in 'ABC'],passes])
   pairs.append([group,n,*pair_stats(sub),sum(v['identical']=='1'for v in sub),sum(v['old']=='C'!=v['new'] for v in sub),sum(v['new']=='C'!=v['old'] for v in sub),sum(v['new']=='A'!=v['old'] for v in sub),sum(v['old']=='A'!=v['new']for v in sub)])
   for p in 'ABC':
    for q in 'ABC':trans.append([group,p,q,sum(x['old']==p and x['new']==q for x in sub)])
   for tag in 'QNTRPEMS':
    subset=[x for x in sub if tag in rr[x['clip']]]
    if subset:risk.append([group,tag,len(subset),*[sum(v[model]==grade for v in subset)for grade in 'AC'for model in ('old','new')]])
 for name,data in [('summary',summary),('paired',pairs),('transitions',trans),('risks-by-group',risk)]:
  path=root/(name+'.tsv')
  if sys.argv[1:]==['--write']:path.write_text(render(data),encoding='utf8')
  assert path.read_text(encoding='utf8')==render(data)
 print(render(summary)+render(pairs),end='')
if __name__=='__main__':check()
