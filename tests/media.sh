#!/usr/bin/env bash
# Input is a short (less than one minute) Japanese WAV or video with one audio track.
set -euo pipefail
INPUT=$(realpath "$1")
cd "$(dirname "$0")/.."
mkdir -p out/media
cd out/media
ffmpeg -v error -y -f lavfi -i color=s=160x120:r=2 -i "$INPUT" -c:v libx264 -ac 1 -ar 48000 -c:a aac -shortest one.mp4
ffmpeg -v error -y -i one.mp4 -c:v copy -ac 2 -ar 44100 -c:a libmp3lame stereo.mkv
ffmpeg -v error -y -i one.mp4 -c:v libvpx -ac 2 -ar 48000 -c:a libopus stereo.webm
ffmpeg -v error -y -i one.mp4 -vn -af 'pan=5.1|FC=c0' -ar 48000 -c:a flac center.flac
ffmpeg -v error -y -i one.mp4 -vn -ar 16000 -ac 1 -c:a pcm_s16le mono.wav
ffmpeg -v error -y -i one.mp4 -vn -ar 24000 -ac 2 -c:a aac stereo.m4a
spec=()
for f in one.mp4 stereo.mkv stereo.webm center.flac mono.wav stereo.m4a; do
    ffmpeg -v error -y -i "$f" -vn -c:a pcm_s16le -f s16le "$f.raw"
    spec+=("out/media/$f.raw:$(ffprobe -v error -select_streams a:0 -show_entries stream=sample_rate,channels -of csv=p=0 "$f" |tr "," ":")")
done
cd ../..
bash tests/run.sh "${spec[@]}"
