#!/usr/bin/env bash
# Linux only. Run after native/linux.sh and tests/long-video.sh, from project root.
# Test-only copies record every FP32 score BEFORE argmax, grouped in Java request
# order. Captures may contain private information. Use the public test clip.
set -euo pipefail
umask 077
ref=${1:?path to 1.3.2 native/hibikimt.cpp}
model=${2:?path to pinned GGUF}
rec=${3:?path to old.rec}
: "${LLAMA_SRC:?}"
inc=${JNI_INCLUDE:-${JAVA_HOME:?}/include}
lib=${NATIVE_OUT:-native/out}/linux/build/llama
d=$(mktemp -d)
trap 'rm -rf "$d"' EXIT
test "$(git hash-object "$ref")" = c5385df478f674be6af586a72cd9d750409553ad
echo "bae6e591103654ff43ef0de7d1492f6e6df1f955505f6bb2cc52e86fc399a942  $model" | sha256sum -c -
java -m jdk.compiler/com.sun.tools.javac.Main -d "$d" src/app/hibiki/{NativeMt,Mt,MtLookahead,Gguf,Phrases,Cue,Subtitles}.java tests/DeviceMt.java
python3 - "$ref" "$d" <<'PY'
from pathlib import Path
import sys
ref,d=map(Path,sys.argv[1:])
for name,path in [('old',ref),('new',Path('native/hibikimt.cpp'))]:
    s=path.read_text()
    def patch(a,b,n=1):
        global s
        if s.count(a)!=n: raise ValueError('Review instrumentation at '+a)
        s=s.replace(a,b)
    patch('struct Engine {', r"""
    // File descriptor 3 is the temporary binary stream opened by logits.sh.
    static void record(const void *data, size_t n) {
        auto p=static_cast<const char *>(data);
        while(n){
            auto k=::write(3,p,n);
            if(k<=0) std::abort();
            p+=k; n-=k;
        }
    }
    static void dump(const float *f) {
        record("T",1);
        record(f,120818*sizeof(float));
    }
    struct Engine {""")
    fn='std::string generate(const std::string &prompt, int limit) {'
    patch(fn,fn+'\n        record("P",1);')
    check='if (!scores) throw Error("MT logits unavailable");'
    save='if (llama_vocab_n_tokens(vocab)!=120818) std::abort();'
    if name=='new':
        patch('struct Prediction {','struct Prediction { std::vector<std::vector<float>> trace;')
        patch('int remaining) {','int remaining, Prediction *capture=nullptr) {')
        patch('p.text,p.limit);','p.text,p.limit,&p);')
        patch('p.text,p.limit-p.generated);','p.text,p.limit-p.generated,&p);',2)
        save+='if(capture) capture->trace.emplace_back(scores,scores+120818); else dump(scores);'
        patch('committed = p.lane;', '''if(p.trace.empty()) std::abort();
            for(auto &row:p.trace) dump(row.data());
            fprintf(stderr,"consumed %zu\\n",p.trace.size());
            committed = p.lane;''')
    else:
        save+='dump(scores);'
    patch(check,check+'\n            '+save)
    (d/name).mkdir()
    (d/name/'capture.cpp').write_text(s)
PY
for name in old new; do
    g++ -std=c++17 -O3 -DNDEBUG -shared -fPIC -fvisibility=hidden -Inative \
        -I"$inc" -I"$inc/linux" -I"$LLAMA_SRC/ggml/include" -I"$LLAMA_SRC/include" \
        "$d/$name/capture.cpp" -o "$d/$name/libhibikimt.so" -Wl,--start-group \
        "$lib"/src/libllama.a "$lib"/ggml/src/*.a -Wl,--end-group -lpthread -ldl
    # Keep a dedicated descriptor away from the JVM's own open() calls.
    java -Xmx384m -Xcheck:jni -Djava.library.path="$d/$name" -cp "$d" app.hibiki.DeviceMt \
        "$name" "$model" "$rec" "$d/$name/result" 3>"$d/$name/trace" 2>"$d/$name/log" || { cat "$d/$name/log";exit 1; }
done
for f in trace result.mt result.srt;do cmp "$d/old/$f" "$d/new/$f";done
python3 - "$d/new" <<'PY'
from pathlib import Path
import sys
d=Path(sys.argv[1])
batched=[int(x.split()[1]) for x in (d/'log').read_text().splitlines() if x.startswith('consumed ')]
requests=steps=0
with (d/'trace').open('rb') as f:
    while True:
        marker=f.read(1)
        if not marker: break
        if marker==b'P':requests+=1
        elif marker==b'T':
            if len(f.read(120818*4))!=120818*4:raise RuntimeError('short trace')
            steps+=1
        else:raise RuntimeError('invalid trace')
if not (0<sum(batched)<=steps and len(batched)<=requests):raise RuntimeError('no verified batches')
print(f'PASS {requests} requests, {len(batched)} batched, {steps} decoding steps, {steps*120818} bitwise identical logits')
PY
