#!/usr/bin/env bash
# Run in the project root after building the two Linux JNI libraries.
# Arguments: video.webm, directory holding v1.3.2 libhibikimt.so, new output folder.
set -euo pipefail
: "${ORT_JAR:?}" "${ANDROID_JAR:?}"
video=$(realpath "$1")
ref=$(realpath "$2")
new=$(realpath "${MT_NATIVE:-native/out/linux}")
dir=$3
mkdir "$dir"
mkdir "$dir"/{classes,hy3-18b}
cp "${GGUF:-assets/mt/ja-zh.gguf}" "$dir/hy3-18b/model.gguf"
echo "bae6e591103654ff43ef0de7d1492f6e6df1f955505f6bb2cc52e86fc399a942  $dir/hy3-18b/model.gguf" | sha256sum -c -
sha256sum "$video" "$ref/libhibikimt.so" "$new/libhibikimt.so"
test ! "$ref/libhibikimt.so" -ef "$new/libhibikimt.so"
cp="$dir/classes:$ORT_JAR:$ANDROID_JAR"
java -m jdk.compiler/com.sun.tools.javac.Main -cp "$cp" -d "$dir/classes" \
    src/app/hibiki/{Asr,Haas*,English*,NativeMt,Mt,MtLookahead,Gguf,Phrases,Subtitles,SrtInput,Cue}.java \
    tests/{ExactBench,VideoBench}.java
run() {
    local serial=false
    if [[ "$1" == "$ref" ]];then serial=true;fi
    python3 tests/measure-video.py java -Dhibiki.serial="$serial" -Xmx384m -Djava.library.path="$1" -cp "$cp" \
        app.hibiki.VideoBench "$2" "$dir" 4 "$dir/$3" | tee "$dir/$3.log"
}
run "$ref" "$video" old
run "$new" "$video" new
cmp "$dir/old.rec" "$dir/new.rec"
# Reverse order, replay the same recognized text to isolate translation RSS.
run "$new" "$dir/old.rec" new-mt
run "$ref" "$dir/old.rec" old-mt
for tag in new new-mt old-mt; do
    for ext in mt srt; do cmp "$dir/old.$ext" "$dir/$tag.$ext"; done
done
sha256sum "$dir"/{old,new}.{rec,mt,srt}
