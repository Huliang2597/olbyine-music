cmake_minimum_required(VERSION 3.22.1)
project(olbyineusb C CXX)
add_library(olbyineusb SHARED olbyine_usb.c)
find_library(log-lib log)
target_link_libraries(olbyineusb ${log-lib})

# 歌词样式的原生部分（隐喻的 Vulkan 后端，试验）
add_subdirectory(fx)
