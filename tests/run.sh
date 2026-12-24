#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p out/check
AJ=${ANDROID_JAR:-${ANDROID_SDK_ROOT:-}/platforms/android-35/android.jar}
cp="out/check:$AJ:libs/jaad-aac-0.8.8.jar"
java -m jdk.compiler/com.sun.tools.javac.Main -d out/check -cp "$cp" src/app/hibiki/{AudioDecoder,AacLc,Cue,Subtitles,Phrases,Mt,Gguf,NativeMt}.java tests/{AudioDecoderTest,SubtitlesTest,DialogueTest,mt/ReviewTest}.java
java -Xmx32m -cp "$cp" app.hibiki.AudioDecoderTest
java -Xmx32m -cp "$cp" app.hibiki.SubtitlesTest
java -Xmx32m -cp "$cp" app.hibiki.DialogueTest
java -Xmx32m -cp "$cp" app.hibiki.ReviewTest
if [[ $# -eq 0 && -z "${ORT_JAR:-}" ]]; then exit; fi
: "${ORT_JAR:?Path of host ORT with native library}"
cp="$cp:$ORT_JAR"
java -m jdk.compiler/com.sun.tools.javac.Main -d out/check -cp "$cp" src/app/hibiki/{NativeMt,Mt,Gguf,Asr,Haas*,Phrases}.java tests/{AsrTest,PipelineTest,TokenTest,StorageTest}.java
java -Xmx64m -cp "$cp" app.hibiki.TokenTest
java -Xmx96m -cp "$cp" app.hibiki.StorageTest assets/asr
if [[ $# -eq 0 ]]; then exit; fi
: "${MT_NATIVE:?Path of Linux libhibikimt.so}"
java -Xmx160m -Djava.library.path="$MT_NATIVE" -cp "$cp" app.hibiki.PipelineTest "$@"
