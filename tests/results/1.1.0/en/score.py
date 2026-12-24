"""Score test-clean/test-other English speech; raw transcripts remain outside reports."""
from pathlib import Path
import csv,re,unicodedata,hashlib,sys
def read(path):
 with Path(path).open(encoding='utf-8')as f:
  return [line.rstrip('\r\n').split('\t') for line in f]
def words(s):
 s=unicodedata.normalize('NFKC',s).casefold().replace('’',"'").replace('‘',"'")
 return re.findall(r"[^\W_]+(?:'[^\W_]+)*",s)
def align(a,b):
 # Tie resolution: first fewer total edits, then fewer insertions/deletions.
 row=[(i,i,0,0,i)for i in range(len(b)+1)]
 for j,u in enumerate(a,1):
  prev,row=row,[(j,j,0,j,0)]
  for k,v in enumerate(b,1):
   e,g,s,d,i=prev[k-1];sub=int(u!=v)
   same=(e+sub,g,s+sub,d,i)
   e,g,s,d,i=prev[k];delete=(e+1,g+1,s,d+1,i)
   e,g,s,d,i=row[k-1];insert=(e+1,g+1,s,d,i+1)
   row.append(min(same,delete,insert))
 e,g,s,d,i=row[-1]
 assert e==s+d+i and len(b)==len(a)+i-d
 return s,d,i
def save(path,rows):
 with open(path,'w',encoding='utf-8')as f:csv.writer(f,delimiter='\t',lineterminator='\n').writerows(rows)
def summary(rows):
 report=[['group','clips','ref_words','substitutions','deletions','insertions','edits','WER_pct','exact','blank']]
 for prefix,name in [('C','test-clean'),('O','test-other'),('','combined')]:
  subset=[r for r in rows if r[0].startswith(prefix)]
  n,s,d,i,e,exact,blank=[sum(int(r[j])for r in subset)for j in range(1,8)]
  assert n and s+d+i==e
  report.append([name,len(subset),n,s,d,i,e,'%.3f'%(100*e/n),exact,blank])
 return report
def main(ref_tsv,hyp_tsv,out):
 manifest=read(Path(__file__).parent/'manifest.tsv')[1:]
 keys={k:hash for k,*_,hash in manifest}
 assert len(keys)==60
 refs={k:t for k,_,t in read(ref_tsv)}
 data=read(hyp_tsv)
 assert len(refs)==len(keys) and set(refs)==set(keys)
 assert len(data)==len(keys) and {r[0]for r in data}==set(keys),'Include missing clips as ID plus tab'
 scores=[]
 for k,text in data:
  assert hashlib.sha256(refs[k].encode()).hexdigest()==keys[k]
  a,b=words(refs[k]),words(text)
  s,d,i=align(a,b)
  scores.append([k,len(a),s,d,i,s+d+i,int(a==b),int(not b),hashlib.sha256(text.encode()).hexdigest()])
 save(out+'-detail.tsv',[['id','ref_words','substitutions','deletions','insertions','edits','exact','blank','hyp_sha256']]+scores)
 ss=summary(scores)
 save(out+'-summary.tsv',ss)
 for r in ss:print(*r)
if __name__=='__main__':
 if len(sys.argv)==2:
  scores=read(sys.argv[1]+'-detail.tsv')[1:]
  assert {k[0]for k in scores}=={k[0]for k in read(Path(__file__).parent/'manifest.tsv')[1:]}
  assert len(scores)==60 and [list(map(str,r))for r in summary(scores)]==read(sys.argv[1]+'-summary.tsv')
  for r in summary(scores):print(*r)
 else:
  main(*sys.argv[1:])
