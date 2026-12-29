#!/bin/bash
set -eu
cd "$(dirname "$0")/../.."
root=$PWD
src=$root/ffmpeg-8.1.4
echo '8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac  ff814.tar.xz' | sha256sum -c -
test -d "$src" || tar xf ff814.tar.xz
ndk=${ANDROID_NDK_HOME:-$root/android-ndk-r28c}/toolchains/llvm/prebuilt/linux-x86_64
bin=$ndk/bin
for abi in "${@}"; do
  out=$root/native/out/$abi
  mkdir -p "$out/media"
  cd "$out/media"
  case $abi in
    arm64-v8a) arch=aarch64;;
    x86_64) arch=x86_64;;
    host) arch=host;;
    *) exit 1;;
  esac
  flags=()
  cc=gcc
  if [[ $arch != host ]]; then
    cc=$bin/$arch-linux-android26-clang
    flags=(--enable-cross-compile --target-os=android --arch=$arch --cc=$cc --cxx=$cc++ --ar=$bin/llvm-ar --nm=$bin/llvm-nm --ranlib=$bin/llvm-ranlib --strip=$bin/llvm-strip --sysroot=$ndk/sysroot)
  else
    cp "$ndk/sysroot/usr/include/jni.h" .
  fi
  test -f ffbuild/config.mak || "$src/configure" "${flags[@]}" --disable-everything --disable-autodetect --disable-programs --disable-doc --disable-debug --disable-network --disable-avdevice --disable-avfilter --disable-swscale --enable-pic --disable-x86asm --disable-symver --enable-small \
    --enable-demuxer=mov,matroska,avi,flv,live_flv,asf,asf_o,mpegps,mpegts,rm,ogg,wav,flac,mp3,aac,ac3,eac3,dts,aiff,caf,ape,amr,truehd,mxf,dv,w64,nut,ivf,bink,smacker,yuv4mpegpipe,wtv,vivo,4xm,au,tta,wv,ape \
    --enable-parser=aac,aac_latm,ac3,dca,flac,mpegaudio,opus,vorbis,mlp,h264,hevc,mpegvideo,mpeg4video \
    --enable-decoder=aac,aac_latm,ac3,eac3,dca,mp1,mp2,mp3,mp3float,vorbis,opus,flac,truehd,mlp,alac,wmapro,wmav1,wmav2,wmalossless,wmavoice,cook,ra_144,ra_288,sipr,atrac3,amrnb,amrwb,pcm_s16le,pcm_s16be,pcm_f32le,pcm_s24le,pcm_s32le,pcm_mulaw,pcm_alaw,pcm_u8,pcm_s24be,pcm_s32be,pcm_bluray,pcm_dvd,adpcm_ima_wav,adpcm_ms,adpcm_swf,nellymoser,speex,ape,wavpack,tta,gsm_ms,binkaudio_dct,binkaudio_rdft
  libs='libavformat/libavformat.a libavcodec/libavcodec.a libswresample/libswresample.a libavutil/libavutil.a'
  make -j8 $libs
  "$cc" -shared -fPIC -O2 -I. -I"$src" "$root/native/media/bridge.c" -Wl,--start-group $libs -Wl,--end-group -lm -ldl -Wl,-z,max-page-size=16384 -Wl,--exclude-libs,ALL -Wl,-z,defs -s -o "$out/libhibikimedia.so"
done
