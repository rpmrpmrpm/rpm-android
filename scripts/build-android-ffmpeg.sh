#!/bin/bash
# Builds FFmpeg for the Android apps, static, for armeabi-v7a and arm64-v8a, in two configurations:
#
#   <work dir>/out/<abi>          libavcodec, libavutil and libswresample with only the decoders the TV
#                                 needs (ALAC, AC-3, E-AC-3), for the :ffmpeg module (Media3's extension)
#   <work dir>/out/media/<abi>    libavformat, libavcodec, libswresample, libavutil and Chromaprint, with
#                                 the parts listed in RPM.Android/media/src/main/cpp/native/
#                                 ffmpeg-components.txt, for the :media module (rpm's media module)
#
# The FFmpeg and Chromaprint versions and their SHA-256 come from scripts/tool-versions.txt, as for every
# other ffmpeg rpm builds.
#
# The decoder flags follow Media3's own build_ffmpeg.sh (libraries/decoder_ffmpeg/src/main/jni, Media3
# 1.11.1), with two differences: --disable-postproc is not passed (FFmpeg 8 has no libpostproc), and the
# compiler is clang itself with --target, because the NDK's per-target names are .cmd wrappers on Windows.
# The media flags follow the browser build of the same module (scripts/build-media.sh in rpm-web): LGPL
# 2.1 or later, which the script reads back from config.h, and Chromaprint with FFmpeg's own FFT and
# without its internal resampler, so the fingerprints equal the desktop's fpcalc.
#
# Runs in MSYS2 on Windows, or in bash on Linux or macOS:
#   scripts/build-android-ffmpeg.sh <ndk path> <work dir>
# For example, from MSYS2 on Windows:
#   scripts/build-android-ffmpeg.sh /d/Android/Sdk/ndk/27.2.12479018 /d/Android/ffmpeg
#
# Set rpm.ffmpegRoot to <work dir>/out in the Gradle properties and the :ffmpeg and :media modules link
# what this writes.
set -eu

NDK="$1"
WORK="$2"
HERE="$(cd "$(dirname "$0")" && pwd)"
# shellcheck disable=SC1091
. "$HERE/tool-versions.txt"
# shellcheck disable=SC1091
. "$HERE/../RPM.Android/media/src/main/cpp/native/ffmpeg-components.txt"

# The API level the libraries are built for. It must not be higher than the app's minSdk.
API=28
# The TV decoders. DECODERS, from ffmpeg-components.txt, is the media module's list.
TV_DECODERS="alac ac3 eac3"

case "$(uname -s)" in
    MINGW*|MSYS*) HOST=windows-x86_64; EXE=.exe ;;
    Linux) HOST=linux-x86_64; EXE= ;;
    Darwin) HOST=darwin-x86_64; EXE= ;;
    *) echo "unknown host $(uname -s)"; exit 1 ;;
esac
TOOLS="$NDK/toolchains/llvm/prebuilt/$HOST/bin"
[ -x "$TOOLS/clang$EXE" ] || { echo "no clang at $TOOLS"; exit 1; }

JOBS="$(nproc 2>/dev/null || sysctl -n hw.ncpu 2>/dev/null || echo 4)"
sha256() { if command -v sha256sum >/dev/null; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi; }

# fetch <url> <file> <sha256>: downloads once, and stops when the file is not the pinned one.
fetch() {
    [ -f "$2" ] || curl -fsSL --retry 3 -o "$2" "$1"
    local got
    got="$(sha256 "$2")"
    [ "$got" = "$3" ] || { echo "$(basename "$2") has sha256 $got, tool-versions.txt pins $3"; exit 1; }
}

mkdir -p "$WORK"
SOURCE="$WORK/ffmpeg-$FFMPEG_VERSION"
fetch "https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz" "$WORK/ffmpeg-$FFMPEG_VERSION.tar.xz" "$FFMPEG_SHA256"
[ -d "$SOURCE" ] || tar -xf "$WORK/ffmpeg-$FFMPEG_VERSION.tar.xz" -C "$WORK"
CHROMA_ARCHIVE="$WORK/chromaprint-$CHROMAPRINT_VERSION.tar.gz"
fetch "https://github.com/acoustid/chromaprint/releases/download/v$CHROMAPRINT_VERSION/chromaprint-$CHROMAPRINT_VERSION.tar.gz" \
    "$CHROMA_ARCHIVE" "$CHROMAPRINT_SHA256"

COMMON="
    --target-os=android
    --enable-cross-compile
    --enable-static
    --disable-shared
    --disable-doc
    --disable-programs
    --disable-everything
    --disable-avdevice
    --disable-avformat
    --disable-swscale
    --disable-avfilter
    --disable-symver
    --enable-swresample
    --extra-ldexeflags=-pie
    --disable-v4l2-m2m
    --disable-vulkan
    --cc=$TOOLS/clang$EXE
    --nm=$TOOLS/llvm-nm$EXE
    --ar=$TOOLS/llvm-ar$EXE
    --ranlib=$TOOLS/llvm-ranlib$EXE
    --strip=$TOOLS/llvm-strip$EXE
    "
for decoder in $TV_DECODERS; do COMMON="$COMMON --enable-decoder=$decoder"; done

build() {
    local abi="$1" arch="$2" cpu="$3" target="$4" cflags="$5" ldflags="$6"
    local dir="$WORK/build/$abi"
    rm -rf "$dir"
    mkdir -p "$dir"
    (
        cd "$dir"
        # shellcheck disable=SC2086
        "$SOURCE/configure" \
            --prefix="$WORK/out/$abi" \
            --arch="$arch" \
            --cpu="$cpu" \
            --extra-cflags="--target=$target$API $cflags" \
            --extra-ldflags="--target=$target$API $ldflags" \
            $COMMON
        make -j"$JOBS"
        make install-libs install-headers
    )
}

# The licence configure settled on, read from its config.h, not assumed from the flags.
check_licence() {
    local line
    line="$(grep -E '^#define FFMPEG_LICENSE ' "$1/config.h")"
    [ "$line" = '#define FFMPEG_LICENSE "LGPL version 2.1 or later"' ] \
        || { echo "configure settled on $line, not LGPL 2.1 or later"; exit 1; }
}

MEDIA="
    --target-os=android
    --enable-cross-compile
    --enable-static
    --disable-shared
    --disable-doc
    --disable-programs
    --disable-autodetect
    --disable-debug
    --disable-network
    --disable-avdevice
    --disable-avfilter
    --disable-swscale
    --disable-symver
    --disable-everything
    --enable-avformat
    --enable-avcodec
    --enable-swresample
    --enable-protocol=file
    --enable-zlib
    --enable-demuxer=$DEMUXERS
    --enable-muxer=$MUXERS
    --enable-decoder=$DECODERS
    --enable-encoder=$ENCODERS
    --enable-parser=$PARSERS
    --enable-bsf=$BSFS
    --disable-v4l2-m2m
    --disable-vulkan
    --cc=$TOOLS/clang$EXE
    --cxx=$TOOLS/clang++$EXE
    --nm=$TOOLS/llvm-nm$EXE
    --ar=$TOOLS/llvm-ar$EXE
    --ranlib=$TOOLS/llvm-ranlib$EXE
    --strip=$TOOLS/llvm-strip$EXE
    "

build_media() {
    local abi="$1" arch="$2" cpu="$3" target="$4" cflags="$5" ldflags="$6"
    local dir="$WORK/build/media/$abi" prefix="$WORK/out/media/$abi"
    rm -rf "$dir" "$prefix"
    mkdir -p "$dir"
    (
        cd "$dir"
        # shellcheck disable=SC2086
        "$SOURCE/configure" \
            --prefix="$prefix" \
            --arch="$arch" \
            --cpu="$cpu" \
            --extra-cflags="--target=$target$API $cflags" \
            --extra-ldflags="--target=$target$API $ldflags" \
            $MEDIA
        check_licence "$dir"
        make -j"$JOBS"
        make install-libs install-headers
    )

    local chroma="$dir/chromaprint-$CHROMAPRINT_VERSION"
    tar -xzf "$CHROMA_ARCHIVE" -C "$dir"
    cat > "$chroma/config.h" <<'CONFIG'
#define HAVE_ROUND 1
#define HAVE_LRINTF 1
#define USE_SWRESAMPLE 1
#define USE_AVTX 1
CONFIG
    mkdir -p "$chroma/objects"
    local name
    for name in audio_processor chroma chroma_resampler chroma_filter spectrum fft fingerprinter image_builder \
                simhash silence_remover fingerprint_calculator fingerprint_compressor fingerprint_decompressor \
                fingerprinter_configuration fingerprint_matcher utils/base64 fft_lib_avtx chromaprint; do
        # shellcheck disable=SC2086
        "$TOOLS/clang++$EXE" --target=$target$API $cflags -fPIC -O3 -std=c++14 -DHAVE_CONFIG_H -DCHROMAPRINT_NODLL \
            -I"$chroma" -I"$chroma/src" -I"$prefix/include" -c "$chroma/src/$name.cpp" -o "$chroma/objects/$(basename "$name").o"
    done
    "$TOOLS/llvm-ar$EXE" rcs "$prefix/lib/libchromaprint.a" "$chroma"/objects/*.o
    cp "$chroma/src/chromaprint.h" "$prefix/include/"
    # rpm_chroma.cpp reads through Chromaprint's own FFmpeg reader, so the :media build needs its sources.
    mkdir -p "$prefix/include/chromaprint-src"
    (cd "$chroma/src" && find . -name '*.h' -exec sh -c 'mkdir -p "$0/$(dirname "$1")" && cp "$1" "$0/$1"' "$prefix/include/chromaprint-src" {} \;)
    cp "$chroma/config.h" "$prefix/include/chromaprint-src/"
}

build armeabi-v7a arm armv7-a armv7a-linux-androideabi "-march=armv7-a -mfloat-abi=softfp" "-Wl,--fix-cortex-a8"
build arm64-v8a aarch64 armv8-a aarch64-linux-android "" ""
build_media armeabi-v7a arm armv7-a armv7a-linux-androideabi "-march=armv7-a -mfloat-abi=softfp" "-Wl,--fix-cortex-a8"
build_media arm64-v8a aarch64 armv8-a aarch64-linux-android "" ""

echo "Built FFmpeg $FFMPEG_VERSION ($TV_DECODERS) into $WORK/out and the media module's FFmpeg and Chromaprint into $WORK/out/media"
