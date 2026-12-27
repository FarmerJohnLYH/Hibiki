#!/usr/bin/env bash
# Args: v1.3.2 Linux JNI directory, optional GGUF path.
set -euo pipefail
d=$(mktemp -d)
trap 'rm -rf "$d"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -d "$d" src/app/hibiki/{NativeMt,Mt,MtLookahead,Gguf,Phrases,Cue}.java tests/BatchReview.java
run(){
    java -Xcheck:jni -Djava.library.path="$1" -Dhibiki.serial="$2" -cp "$d" app.hibiki.BatchReview "$model"
}
model=${2:-assets/mt/ja-zh.gguf}
run "$1" true > "$d/old"
run "${MT_NATIVE:-native/out/linux}" false > "$d/new"
cmp "$d/old" "$d/new"
test "$(wc -l < "$d/new")" -eq 70
echo "70/70 bilingual checks passed"
