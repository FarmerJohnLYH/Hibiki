#!/usr/bin/env bash
# Run from project root. BASE points to a clean checkout of 98dc365.
set -euo pipefail
: "${BASE:?}" "${ORT_JAR:?}" "${ANDROID_JAR:?}" "${MT_NATIVE:?}" "${GGUF:?}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work"/{before,after,hy3-18b}
cp "$GGUF" "$work/hy3-18b/model.gguf"
echo "bae6e591103654ff43ef0de7d1492f6e6df1f955505f6bb2cc52e86fc399a942  $work/hy3-18b/model.gguf" | sha256sum -c -
sed '/preverifyTranslation/d;s/Subtitles.export(zh)/Subtitles.cleanSrt(Subtitles.srt(zh))/' tests/ExactBench.java > "$work/ExactBench.java"
sed 's/Subtitles.export(cues)/Subtitles.cleanSrt(Subtitles.srt(cues))/' tests/ExportBench.java > "$work/ExportBench.java"
cp="$ORT_JAR:$ANDROID_JAR"
for b in before after;do
    src=src; testdir=tests
    if [[ $b == before ]];then src=$BASE/src; testdir=$work;fi
    java -m jdk.compiler/com.sun.tools.javac.Main -cp "$cp" -d "$work/$b" \
        "$src"/app/hibiki/{Asr,Haas*,English*,NativeMt,Mt,Gguf,Phrases,Subtitles,SrtInput,Cue}.java \
        tests/translation/TranslationBench.java "$testdir"/{ExactBench,ExportBench}.java
done
for run in before1 after1 after2 before2;do
    java -Djava.library.path="$MT_NATIVE" -cp "$work/${run%?}:$cp" app.hibiki.ExactBench "$work/$run" "$1" "$2" "$work"
    for suffix in {ja,en}.{rec,mt,srt};do cmp "$work/before1$suffix" "$work/$run$suffix";done
done
for b in before after;do
    java -Xmx384m -cp "$work/$b" app.hibiki.ExportBench "$work/$b-export"
    java -Djava.library.path="$MT_NATIVE" -cp "$work/$b" app.hibiki.TranslationBench "$work/hy3-18b/model.gguf" tests/translation/cases.tsv builtin > "$work/$b.tsv"
    test "$(wc -l < "$work/$b.tsv")" -eq 65
    tail -n+2 "$work/$b.tsv" | cut -f1,2,4- > "$work/$b.text"
done
for suffix in -export.raw -export.srt .text;do cmp "$work/before$suffix" "$work/after$suffix";done
echo "Exact comparisons passed"
