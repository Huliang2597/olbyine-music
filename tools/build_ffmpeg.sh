#!/bin/bash
# 编译应用用到的 FFmpeg（LGPL，只开音频解封装 / 解码 / 重采样），输出动态库到 app/src/main/jniLibs/<abi>/，
# 头文件到 app/src/main/cpp/ffmpeg/include/。
#
# 用法：tools/build_ffmpeg.sh <ffmpeg 源码目录> [abi ...]
#   abi：arm64-v8a armeabi-v7a host（host = 本机，给电脑上的解码测试用，输出静态库到 build/ffmpeg-host）
# 需要 NDK（默认取 app/build.gradle 里的 ndkVersion）。FFmpeg 版本：6.1.2。
set -euo pipefail

SRC=$(cd "$1" && pwd)
shift
ABIS=${*:-arm64-v8a armeabi-v7a}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
NDK_VERSION=$(sed -n "s/.*ndkVersion '\(.*\)'.*/\1/p" "$ROOT/app/build.gradle")
NDK=${ANDROID_NDK:-$SDK/ndk/$NDK_VERSION}
TOOLCHAIN=$NDK/toolchains/llvm/prebuilt/darwin-x86_64
[ -d "$TOOLCHAIN" ] || TOOLCHAIN=$NDK/toolchains/llvm/prebuilt/linux-x86_64
API=29
JOBS=$(sysctl -n hw.ncpu 2>/dev/null || nproc)

# 全部音频解码器（libavcodec/allcodecs.c 里 audio / PCM / DPCM / ADPCM 几段，外加原生 Speex）
DECODERS="aac aac_fixed aac_latm ac3 ac3_fixed acelp_kelvin alac als amrnb amrwb apac ape aptx aptx_hd atrac1 atrac3 \
atrac3al atrac3p atrac3pal atrac9 binkaudio_dct binkaudio_rdft bmv_audio bonk cook dca dfpwm dolby_e dsd_lsbf \
dsd_msbf dsd_lsbf_planar dsd_msbf_planar dsicinaudio dss_sp dst eac3 evrc fastaudio ffwavesynth flac ftr \
g723_1 g729 gsm gsm_ms hca hcom hdr iac ilbc imc interplay_acm mace3 mace6 metasound misc4 mlp mp1 mp1float \
mp2 mp2float mp3float mp3 mp3adufloat mp3adu mp3on4float mp3on4 mpc7 mpc8 msnsiren nellymoser on2avc opus osq \
paf_audio qcelp qdm2 qdmc ra_144 ra_288 ralf sbc shorten sipr siren smackaud sonic tak truehd truespeech tta \
twinvq vmdaudio vorbis wavarc wavpack wmalossless wmapro wmav1 wmav2 wmavoice ws_snd1 xma1 xma2 pcm_alaw \
pcm_bluray pcm_dvd pcm_f16le pcm_f24le pcm_f32be pcm_f32le pcm_f64be pcm_f64le pcm_lxf pcm_mulaw pcm_s8 \
pcm_s8_planar pcm_s16be pcm_s16be_planar pcm_s16le pcm_s16le_planar pcm_s24be pcm_s24daud pcm_s24le \
pcm_s24le_planar pcm_s32be pcm_s32le pcm_s32le_planar pcm_s64be pcm_s64le pcm_sga pcm_u8 pcm_u16be pcm_u16le \
pcm_u24be pcm_u24le pcm_u32be pcm_u32le pcm_vidc cbd2_dpcm derf_dpcm gremlin_dpcm interplay_dpcm roq_dpcm \
sdx2_dpcm sol_dpcm xan_dpcm wady_dpcm adpcm_4xm adpcm_adx adpcm_afc adpcm_agm adpcm_aica adpcm_argo adpcm_ct \
adpcm_dtk adpcm_ea adpcm_ea_maxis_xa adpcm_ea_r1 adpcm_ea_r2 adpcm_ea_r3 adpcm_ea_xas adpcm_g722 adpcm_g726 \
adpcm_g726le adpcm_ima_acorn adpcm_ima_amv adpcm_ima_alp adpcm_ima_apc adpcm_ima_apm adpcm_ima_cunning \
adpcm_ima_dat4 adpcm_ima_dk3 adpcm_ima_dk4 adpcm_ima_ea_eacs adpcm_ima_ea_sead adpcm_ima_iss adpcm_ima_moflex \
adpcm_ima_mtf adpcm_ima_oki adpcm_ima_qt adpcm_ima_rad adpcm_ima_ssi adpcm_ima_smjpeg adpcm_ima_wav \
adpcm_ima_ws adpcm_ms adpcm_mtaf adpcm_psx adpcm_sbpro_2 adpcm_sbpro_3 adpcm_sbpro_4 adpcm_swf adpcm_thp \
adpcm_thp_le adpcm_vima adpcm_xa adpcm_xmd adpcm_yamaha adpcm_zork speex"
# 解封装和解析器全开：很多游戏 / 老格式只有 FFmpeg 认识；网络类的会因为 --disable-network 自动关掉

COMMON=(
  --disable-everything --disable-programs --disable-doc --disable-avdevice --disable-avfilter
  --disable-swscale --disable-postproc --disable-network --disable-debug --disable-autodetect
  --enable-avformat --enable-avcodec --enable-swresample --enable-pic
)
for d in $DECODERS; do COMMON+=(--enable-decoder="$d"); done
COMMON+=(--enable-demuxers --enable-parsers --disable-demuxer=image2 --disable-demuxer=image2pipe)

for ABI in $ABIS; do
  BUILD=$ROOT/build/ffmpeg-$ABI
  rm -rf "$BUILD" && mkdir -p "$BUILD"
  cd "$BUILD"
  if [ "$ABI" = host ]; then
    "$SRC/configure" "${COMMON[@]}" --disable-asm --enable-static --disable-shared --prefix="$BUILD/out" >/dev/null
  else
    case $ABI in
      arm64-v8a) ARCH=aarch64; CPU=armv8-a; TRIPLE=aarch64-linux-android; EXTRA="" ;;
      armeabi-v7a) ARCH=arm; CPU=armv7-a; TRIPLE=armv7a-linux-androideabi; EXTRA="-mfpu=neon -mfloat-abi=softfp" ;;
    esac
    "$SRC/configure" "${COMMON[@]}" \
      --target-os=android --enable-cross-compile --arch=$ARCH --cpu=$CPU \
      --cc="$TOOLCHAIN/bin/$TRIPLE$API-clang" --cxx="$TOOLCHAIN/bin/$TRIPLE$API-clang++" \
      --ar="$TOOLCHAIN/bin/llvm-ar" --nm="$TOOLCHAIN/bin/llvm-nm" --ranlib="$TOOLCHAIN/bin/llvm-ranlib" \
      --strip="$TOOLCHAIN/bin/llvm-strip" --sysroot="$TOOLCHAIN/sysroot" \
      --extra-cflags="-O2 $EXTRA" --extra-ldflags="-Wl,-z,max-page-size=16384" \
      --enable-shared --disable-static --enable-neon --prefix="$BUILD/out" >/dev/null
  fi
  make -j"$JOBS" >/dev/null 2>&1 || make -j1
  make install >/dev/null
  if [ "$ABI" != host ]; then
    mkdir -p "$ROOT/app/src/main/jniLibs/$ABI"
    for lib in avutil swresample avcodec avformat; do
      "$TOOLCHAIN/bin/llvm-strip" --strip-unneeded -o "$ROOT/app/src/main/jniLibs/$ABI/lib$lib.so" "$BUILD/out/lib/lib$lib.so"
      # configure 会把本机路径写进库里，换成等长的占位，不影响其它内容
      LC_ALL=C HOME_DIR=$HOME perl -0777 -pi -e 'my $h = $ENV{HOME_DIR}; my $r = substr("/home/build" . ("_" x length $h), 0, length $h); s/\Q$h\E/$r/g' \
        "$ROOT/app/src/main/jniLibs/$ABI/lib$lib.so"
    done
    rm -rf "$ROOT/app/src/main/cpp/ffmpeg/include"
    mkdir -p "$ROOT/app/src/main/cpp/ffmpeg"
    cp -R "$BUILD/out/include" "$ROOT/app/src/main/cpp/ffmpeg/include"
  fi
  echo "ffmpeg $ABI done"
done
