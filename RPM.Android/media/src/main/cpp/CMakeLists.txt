# Builds librpmmedia.so from the C module in native/ (copied from rpm-web by rpm/scripts/sync_media.py),
# the JNI functions in media_jni.c, and the static FFmpeg and Chromaprint libraries that
# scripts/build-android-ffmpeg.sh installs into FFMPEG_ROOT/<abi> (the media folder of its output).

cmake_minimum_required(VERSION 3.21.0 FATAL_ERROR)

project(rpmmedia C CXX)

set(CMAKE_CXX_STANDARD 14)

if(NOT DEFINED FFMPEG_ROOT)
    message(FATAL_ERROR "FFMPEG_ROOT is not set; set rpm.ffmpegRoot in the Gradle properties")
endif()
set(ffmpeg_location "${FFMPEG_ROOT}/${ANDROID_ABI}")

# In the order they need each other: Chromaprint uses FFmpeg's FFT in libavutil.
set(media_libs chromaprint avformat avcodec swresample avutil)
foreach(media_lib ${media_libs})
    add_library(${media_lib} STATIC IMPORTED)
    set_target_properties(${media_lib} PROPERTIES IMPORTED_LOCATION "${ffmpeg_location}/lib/lib${media_lib}.a")
endforeach()

file(GLOB media_sources CONFIGURE_DEPENDS native/*.c native/*.cpp)
add_library(rpmmedia SHARED ${media_sources} media_jni.c)

# rpm_chroma.cpp reads through Chromaprint's own FFmpeg reader, so it needs Chromaprint's source headers
# and their config.h, which the build script copies to include/chromaprint-src. FFmpeg's and Chromaprint's
# headers are included as system headers, so their warnings do not show in this build.
target_include_directories(rpmmedia PRIVATE native)
target_include_directories(rpmmedia SYSTEM PRIVATE
                           "${ffmpeg_location}/include"
                           "${ffmpeg_location}/include/chromaprint-src")
target_compile_definitions(rpmmedia PRIVATE HAVE_CONFIG_H CHROMAPRINT_NODLL)
target_compile_options(rpmmedia PRIVATE -Wall $<$<COMPILE_LANGUAGE:CXX>:-Wno-deprecated-declarations>)

set_target_properties(rpmmedia PROPERTIES
                      C_VISIBILITY_PRESET hidden
                      CXX_VISIBILITY_PRESET hidden
                      VISIBILITY_INLINES_HIDDEN ON)

find_library(android_log_lib log)
target_link_libraries(rpmmedia PRIVATE ${media_libs} z ${android_log_lib})

# --exclude-libs keeps the symbols of the static libraries out of the library's exports, so only the JNI
# functions are exported and nothing clashes with the FFmpeg inside libffmpegJNI.so. max-page-size lets
# the library load on devices with 16 KB pages, which Google Play requires.
target_link_options(rpmmedia PRIVATE "-Wl,--exclude-libs,ALL" "-Wl,-z,max-page-size=16384")

# The same as for libffmpegJNI.so: needed for arm64-v8a from NDK 23.1.7779620 on (google/ExoPlayer#9933).
if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_link_options(rpmmedia PRIVATE "-Wl,-Bsymbolic")
endif()
