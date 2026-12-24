"""Run on Linux from the project directory. Input WAV, first 7 s. Exercises a genuine AAC-LC software decode."""
import subprocess as sp, pathlib, os, json, struct, sys, numpy as np
w=pathlib.Path('out/aac')
w.mkdir(exist_ok=True,parents=True)
src=pathlib.Path('src/app/hibiki')
cp=f"{w}:libs/jaad-aac-0.8.8.jar:"+os.environ['ANDROID_JAR']
def run(*args):return sp.check_output(args)
run('java','-XX:TieredStopAtLevel=1','-m','jdk.compiler/com.sun.tools.javac.Main','-d',w,'-cp',cp,src/'AudioDecoder.java',src/'AacLc.java','tests/AacLcTest.java')
for hz,ch in [(48000,1),(44100,2),(16000,1),(24000,2)]:
 m=w/'test.m4a'
 run('ffmpeg','-v','error','-y','-i',sys.argv[1],'-t','7','-vn','-c:a','aac','-ac',str(ch),'-ar',str(hz),'-b:a','96k',m)
 x=json.loads(run('ffprobe','-v','error','-select_streams','a','-show_entries','packet=pos,size,pts_time:stream=extradata','-show_data','-of','json',m))
 asc=bytes.fromhex(x['streams'][0]['extradata'].strip().split(': ')[1].split('  ')[0])
 payload=m.read_bytes()
 with (w/'encoded').open('wb') as f:
    f.write(struct.pack('>i',len(asc))+asc+struct.pack('>i',len(x['packets'])))
    for r in x['packets']:
        k,l=int(r['pos']),int(r['size'])
        f.write(struct.pack('>qi',round(float(r['pts_time'])*1e6),l)+payload[k:k+l])
 run('java','-cp',cp,'app.hibiki.AacLcTest',w/'encoded',w/'decoded')
 j=np.fromfile(w/'decoded',dtype='<f4')
 ref=np.frombuffer(run('ffmpeg','-v','error','-i',m,'-ar','16000','-ac','1','-f','f32le','pipe:1'),dtype='<f4')
 n=min(len(j),len(ref))
 corr=np.corrcoef(j[:n],ref[:n])[0,1]
 print(hz,ch,len(j),len(ref),round(corr,6),flush=True)
 assert abs(len(j)-len(ref))<12 and corr>.95
