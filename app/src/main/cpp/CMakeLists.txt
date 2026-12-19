cmake_minimum_required(VERSION 3.22.1)
project(olbyineusb C CXX)
# 断言里的 __FILE__ 不带上编译机器的本机路径
add_compile_options("-ffile-prefix-map=${ANDROID_NDK}=ndk" "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=cpp")

add_library(olbyineusb SHARED olbyine_usb.c)
find_library(log-lib log)
target_link_libraries(olbyineusb ${log-lib})

# 歌词样式的原生部分（隐喻的 Vulkan 后端，试验）
add_subdirectory(fx)

# 用 FFmpeg 解码安卓不认识的音频格式（TTA / TAK / WavPack / WMA / DTS / AC3 / MPC …）
add_subdirectory(ff)
