#!/usr/bin/env bash
set -euo pipefail
file=$(realpath "$1")
cd "$(dirname "$0")/../.."
AJ="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
D8="$ANDROID_SDK_ROOT/build-tools/35.0.0/d8"
ADB="$ANDROID_SDK_ROOT/platform-tools/adb"
test -x "$ADB" && test -f "$file"
mkdir -p out
tmp=$(mktemp -d "$PWD/out/probe-XXXXXXXX")
mkdir -p "$tmp/classes"
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options -d "$tmp/classes" -cp "$AJ:libs/jaad-aac-0.8.8.jar" src/app/hibiki/{AudioDecoder,AacLc}.java tests/device/{PCMProbe,SoftProbe}.java
python3 -m zipfile -c "$tmp/classes.jar" "$tmp"/classes/*
"$D8" --min-api 26 --lib "$AJ" --output "$tmp/probe.jar" "$tmp/classes.jar" libs/jaad-aac-0.8.8.jar
remote=$("$ADB" shell 'mktemp -d /data/local/tmp/hibiki.XXXXXXXX' |tr -d '\r')
[[ $remote =~ ^/data/local/tmp/hibiki\.[a-zA-Z0-9]+$ ]]
"$ADB" push "$tmp/probe.jar" "$remote/probe.jar"
"$ADB" push "$file" "$remote/sample.mp4"
"$ADB" shell "cd $remote && chmod 444 probe.jar && CLASSPATH=$remote/probe.jar app_process /system/bin app.hibiki.SoftProbe $remote/sample.mp4"
"$ADB" pull "$remote/sample.mp4.pcm" "$tmp/soft-output.pcm"
cd "$tmp"
ffmpeg -loglevel error -i "$file" -vn -ac 1 -ar 16000 -f s16le ffmpeg-output.pcm
python3 ../../tests/device/pcm_corr.py soft-output.pcm
