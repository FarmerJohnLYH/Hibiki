#!/usr/bin/env bash
# From the project root. Build only with --compile. No APK installation required.
set -euo pipefail
: "${ANDROID_JAR:?}" "${R8_JAR:?}"
bt=${BUILD_TOOLS:-${ANDROID_SDK_ROOT:-}/build-tools/35.0.0}
dir=$(mktemp -d)
remote=
cleanup(){
    if [[ "$remote" =~ ^/data/local/tmp/hibiki[.][a-zA-Z0-9]+$ ]];then
        adb shell "rm -rf '$remote'" || true
    fi
    rm -rf "$dir"
}
trap cleanup EXIT
mkdir "$dir/classes" "$dir/old" "$dir/new"
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
    -bootclasspath "$ANDROID_JAR:$bt/core-lambda-stubs.jar" -d "$dir/classes" \
    src/app/hibiki/{Cue,Subtitles,Phrases,NativeMt,Mt,MtLookahead,Gguf}.java tests/DeviceMt.java
java -cp "$R8_JAR" com.android.tools.r8.D8 --release --min-api 26 --lib "$ANDROID_JAR" \
    --output "$dir/bench.jar" "$dir"/classes/app/hibiki/*.class
if [[ ${1:-} == --compile ]];then echo "Android replay DEX built";exit 0;fi
ref=${1:?v1.3.2 APK}
current=${2:?v1.3.3 APK}
model=${3:?GGUF}
rec=${4:?Japanese .rec}
for name in old new; do
    apk=$ref
    if [[ "$name" == new ]]; then apk=$current; fi
    unzip -p "$apk" lib/arm64-v8a/libhibikimt.so > "$dir/$name/libhibikimt.so"
done
echo "a4f1f09588551bd2ac31c7dc433cc15865cd9a2ae7344acd781669eb92ca3820  $dir/old/libhibikimt.so" | sha256sum -c -
echo "$(awk '$2=="native/out/arm64-v8a/libhibikimt.so"{print $1}' inputs.sha256)  $dir/new/libhibikimt.so" | sha256sum -c -
echo "bae6e591103654ff43ef0de7d1492f6e6df1f955505f6bb2cc52e86fc399a942  $model" | sha256sum -c -
sha256sum "$rec"
adb shell getprop ro.product.cpu.abilist64 | grep -F arm64-v8a
adb shell getprop ro.soc.model
remote=$(adb shell 'umask 077 && mktemp -d /data/local/tmp/hibiki.XXXXXXXX' | tr -d '\r')
[[ "$remote" =~ ^/data/local/tmp/hibiki[.][a-zA-Z0-9]+$ ]]
adb push "$dir/bench.jar" "$dir/old" "$dir/new" "$remote/"
adb push "$model" "$remote/model.gguf"
adb push "$rec" "$remote/input.rec"
adb shell "chmod 400 $remote/bench.jar $remote/model.gguf $remote/input.rec && chmod 500 $remote/old/libhibikimt.so $remote/new/libhibikimt.so"
run(){
    echo "$2"
    adb shell "cd $remote && HIBIKI_MT_BENCH=${3:-stats} CLASSPATH=$remote/bench.jar app_process64 -Djava.library.path=$remote/$1 /system/bin app.hibiki.DeviceMt $1 $remote/model.gguf input.rec $2"
    for ext in mt srt; do
        adb pull "$remote/$2.$ext" "$dir/$2.$ext"
        cmp "$dir/A1.$ext" "$dir/$2.$ext"
    done
}
run old A1
if [[ ${WITH_CPU:-0} == 1 ]];then run new C1 cpu;fi
run new B1
run new B2
if [[ ${WITH_CPU:-0} == 1 ]];then run new C2 cpu;fi
run old A2
sha256sum "$dir"/*.{mt,srt}
