"""Restore the selected LibriSpeech clips. Supply the cropped official test archives as arguments."""
from pathlib import Path
import csv,hashlib,subprocess,sys,tarfile
root=Path(__file__).resolve().parent
def load(fn):
 with (root/fn).open(encoding='utf-8')as f:
  return list(csv.DictReader(f,delimiter='\t'))
def sha(buf):return hashlib.sha256(buf).hexdigest()
def extract(archive,group,rows):
 expected={'test-clean':'d923fddb3a61244c1c6bbc2f65553984ba2121387586e808f28377c639fa70be',
           'test-other':'846fd3ac8bbb750bccb27411e33a25d7e5ac85b2b130bf12aab519ccfa59193e'}
 with archive.open('rb')as f:data=f.read(51200001)
 if sha(data)!=expected[group]:raise ValueError('Unexpected test archive prefix')
 selected={r['utterance']:r for r in rows if r['split']==group}
 refs={};paths={}
 import io
 with tarfile.open(fileobj=io.BytesIO(data),mode='r|gz')as t:
  try:
   for item in t:
    if item.name.endswith('.trans.txt'):
     for line in t.extractfile(item).read().decode().splitlines():
      k,s=line.split(' ',1)
      if k in selected:
       assert sha(s.encode())==selected[k]['reference_sha256']
       refs[k]=s
    elif item.name.endswith('.flac'):
     k=Path(item.name).stem
     if k not in selected:continue
     r=selected[k];b=t.extractfile(item).read()
     assert sha(b)==r['flac_sha256']
     pcm=subprocess.run(['ffmpeg','-loglevel','error','-f','flac','-i','pipe:0','-f','f32le','-ar','16000','-ac','1','-'],input=b,capture_output=True,check=True).stdout
     assert sha(pcm)==r['pcm_sha256'] and len(pcm)==int(r['samples'])*4
     p=folder/(r['id']+'.f32')
     p.write_bytes(pcm)
     paths[k]=p.resolve()
    if len(refs)==len(paths)==len(selected):break
  except (EOFError,tarfile.ReadError):pass
 assert set(selected)==set(refs)==set(paths)
 return {k:(paths[k],s)for k,s in refs.items()}
if __name__=='__main__':
 _,clean,other,target=sys.argv
 folder=Path(target)
 folder.mkdir(exist_ok=False,parents=True)
 a,b=load('manifest.tsv'),load('mtmanifest.tsv')
 assert len(a)==60 and len(b)==20
 assert not {r['utterance'].split('-')[0]for r in a}&{r['utterance'].split('-')[0]for r in b}
 clips=extract(Path(clean),'test-clean',a+b)
 clips.update(extract(Path(other),'test-other',a+b))
 for name,group in [('refs.tsv',a),('mtrefs.tsv',b)]:
  with (folder/name).open('w',encoding='utf-8') as f:
   csv.writer(f,delimiter='\t',lineterminator='\n').writerows([[r['id'],*clips[r['utterance']]] for r in group])
 print('Verified',len(clips),'clips')
