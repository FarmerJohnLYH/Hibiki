#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
d=$(mktemp -d)
trap 'rm -rf "$d"' EXIT
cp="$d:${ANDROID_JAR:-../build-tools/android-35/android.jar}:libs/jaad-aac-0.8.8.jar"
java -m jdk.compiler/com.sun.tools.javac.Main -d "$d" -cp "$cp" src/app/hibiki/{AudioDecoder,AacLc}.java tests/MediaTest.java
gen(){
 ffmpeg -nostdin -v error -f lavfi -i color=size=160x128:rate=25:duration=2 -f lavfi -i sine=440:r=48000:d=2 "$@"
}
for spec in mp4:mpeg4:aac mov:mpeg4:alac mov:mpeg4:pcm_s16le m4v:mpeg4:aac 3gp:mpeg4:aac 3g2:mpeg4:aac webm:libvpx:libopus webm:libvpx-vp9:libvorbis avi:mpeg4:libmp3lame avi:mpeg4:pcm_s16le avi:mpeg4:adpcm_ima_wav flv:flv:libmp3lame flv:flv:aac wmv:wmv2:wmav2 asf:wmv2:wmav1 ts:mpeg2video:mp2 ts:libx264:aac m2ts:mpeg2video:ac3 mpg:mpeg2video:mp2 vob:mpeg2video:ac3 ogv:libtheora:libvorbis rm:rv10:ac3 nut:mpeg4:pcm_s16le mkv:libx265:aac mkv:libaom-av1:libopus;do
 IFS=: read -r ext v a <<< "$spec"
 opts=()
 if [[ $v == libx265 ]];then opts=(-x265-params pools=none:log-level=error);fi
 if [[ $ext == m4v ]];then opts=(-f mp4);fi
 gen -c:v "$v" -threads 2 -c:a "$a" "${opts[@]}" "$d/$v-$a.$ext"
done
for a in aac ac3 eac3 dca truehd libmp3lame mp2 flac alac libopus libvorbis pcm_s16le pcm_s24le pcm_f32le; do
 gen -c:v mpeg4 -c:a "$a" -strict -2 -ac 2 "$d/mpeg4-$a.mkv"
done
gen -f lavfi -i sine=880:r=48000:d=2 -map 0:v -map 2:a -map 1:a -metadata:s:a:0 language=eng -metadata:s:a:1 language=jpn -c:v mpeg4 -c:a aac "$d/dual-track.mkv"
gen -c:v mpeg4 -ac 6 -c:a ac3 "$d/surround.mkv"
gen -c:v mpeg4 -ar 44100 -c:a aac "$d/44100.mp4"
gen -c:v mpeg4 -ar 16000 -c:a aac "$d/16000.mp4"
gen -an -c:v mpeg4 "$d/reject-silent.mp4"
echo invalid > "$d/reject-invalid.mp4"
(head -c32 /dev/zero;cat "$d/mpeg4-aac.mp4") > "$d/offset.slice"
java --add-opens java.base/java.io=ALL-UNNAMED -Djava.library.path=native/out/host -cp "$cp" app.hibiki.MediaTest "$d"/*.*
