# libolbyineff.so：用 FFmpeg（LGPL，动态链接 jniLibs 里的 libav*.so）解码安卓不认识的音频格式。
# FFmpeg 本身由 tools/build_ffmpeg.sh 编译。
cmake_minimum_required(VERSION 3.22.1)
project(olbyineff C)

set(FFMPEG_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../ffmpeg)
set(FFMPEG_LIBS ${CMAKE_CURRENT_SOURCE_DIR}/../../jniLibs/${ANDROID_ABI})

add_library(olbyineff SHARED ff_core.c ff_jni.c)
target_include_directories(olbyineff PRIVATE ${FFMPEG_DIR}/include)
foreach(lib avformat avcodec swresample avutil)
    add_library(ff_${lib} SHARED IMPORTED)
    set_target_properties(ff_${lib} PROPERTIES IMPORTED_LOCATION ${FFMPEG_LIBS}/lib${lib}.so IMPORTED_NO_SONAME FALSE)
    target_link_libraries(olbyineff ff_${lib})
endforeach()
target_link_options(olbyineff PRIVATE "-Wl,-z,max-page-size=16384")
