# olbyine：歌词样式的原生部分（libolbyinefx.so）：
# - metaphor_vk.cpp：隐喻的 Vulkan 后端，着色器在构建时用 NDK 自带的 glslc 编成 SPIR-V，以数字列表的形式 #include 进来；
# - gx_vk.cpp：雾笺 / 镜台 / 绘光 / 町景共用的 Vulkan 执行器，着色器在运行时用 NDK 自带的 glslang 源码编（下面编成静态库）。
cmake_minimum_required(VERSION 3.22.1)
project(olbyinefx CXX)

set(SHADER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/shaders)
set(SHADER_OUT ${CMAKE_CURRENT_BINARY_DIR}/shaders)
file(MAKE_DIRECTORY ${SHADER_OUT})

if(CMAKE_HOST_SYSTEM_NAME STREQUAL "Windows")
    set(GLSLC_NAME glslc.exe)
else()
    set(GLSLC_NAME glslc)
endif()
find_program(GLSLC ${GLSLC_NAME}
    HINTS ${ANDROID_NDK}/shader-tools/${ANDROID_HOST_TAG}
          ${CMAKE_ANDROID_NDK}/shader-tools/${ANDROID_HOST_TAG}
    NO_DEFAULT_PATH)
if(NOT GLSLC)
    find_program(GLSLC ${GLSLC_NAME})
endif()
if(NOT GLSLC)
    message(FATAL_ERROR "glslc not found (expected in the NDK's shader-tools)")
endif()

set(SHADER_SOURCES glyph.vert glyph.frag shape.vert shape.frag develop.vert develop.frag)
set(SHADER_INCLUDES shake.glsl glyph_pc.glsl shape_pc.glsl)
set(SHADER_DEPS)
foreach(inc ${SHADER_INCLUDES})
    list(APPEND SHADER_DEPS ${SHADER_DIR}/${inc})
endforeach()
set(SHADER_OUTPUTS)
foreach(src ${SHADER_SOURCES})
    set(out ${SHADER_OUT}/${src}.inc)
    add_custom_command(
        OUTPUT ${out}
        COMMAND ${GLSLC} --target-env=vulkan1.0 -O -mfmt=num -I ${SHADER_DIR} -o ${out} ${SHADER_DIR}/${src}
        DEPENDS ${SHADER_DIR}/${src} ${SHADER_DEPS}
        COMMENT "glslc ${src}"
        VERBATIM)
    list(APPEND SHADER_OUTPUTS ${out})
endforeach()
add_custom_target(olbyinefx_shaders DEPENDS ${SHADER_OUTPUTS})

# glslang：NDK 自带的源码（sources/third_party/shaderc/third_party/glslang），只编 GLSL → SPIR-V 用到的部分，不带 HLSL 和优化器
set(GLSLANG_DIR ${ANDROID_NDK}/sources/third_party/shaderc/third_party/glslang)
if(NOT EXISTS ${GLSLANG_DIR}/glslang/Public/ShaderLang.h)
    set(GLSLANG_DIR ${CMAKE_ANDROID_NDK}/sources/third_party/shaderc/third_party/glslang)
endif()
if(NOT EXISTS ${GLSLANG_DIR}/glslang/Public/ShaderLang.h)
    message(FATAL_ERROR "glslang sources not found in the NDK (sources/third_party/shaderc/third_party/glslang)")
endif()
set(GLSLANG_GEN ${CMAKE_CURRENT_BINARY_DIR}/glslang-gen)
file(WRITE ${GLSLANG_GEN}/glslang/build_info.h
"#ifndef GLSLANG_BUILD_INFO
#define GLSLANG_BUILD_INFO
#define GLSLANG_VERSION_MAJOR 11
#define GLSLANG_VERSION_MINOR 11
#define GLSLANG_VERSION_PATCH 0
#define GLSLANG_VERSION_FLAVOR \"\"
#define GLSLANG_VERSION_GREATER_THAN(major, minor, patch) ((GLSLANG_VERSION_MAJOR) > (major) || ((major) == GLSLANG_VERSION_MAJOR && ((GLSLANG_VERSION_MINOR) > (minor) || ((minor) == GLSLANG_VERSION_MINOR && (GLSLANG_VERSION_PATCH) > (patch)))))
#define GLSLANG_VERSION_GREATER_OR_EQUAL_TO(major, minor, patch) ((GLSLANG_VERSION_MAJOR) > (major) || ((major) == GLSLANG_VERSION_MAJOR && ((GLSLANG_VERSION_MINOR) > (minor) || ((minor) == GLSLANG_VERSION_MINOR && (GLSLANG_VERSION_PATCH >= (patch))))))
#define GLSLANG_VERSION_LESS_THAN(major, minor, patch) ((GLSLANG_VERSION_MAJOR) < (major) || ((major) == GLSLANG_VERSION_MAJOR && ((GLSLANG_VERSION_MINOR) < (minor) || ((minor) == GLSLANG_VERSION_MINOR && (GLSLANG_VERSION_PATCH) < (patch)))))
#define GLSLANG_VERSION_LESS_OR_EQUAL_TO(major, minor, patch) ((GLSLANG_VERSION_MAJOR) < (major) || ((major) == GLSLANG_VERSION_MAJOR && ((GLSLANG_VERSION_MINOR) < (minor) || ((minor) == GLSLANG_VERSION_MINOR && (GLSLANG_VERSION_PATCH <= (patch))))))
#endif
")
file(GLOB GLSLANG_MI ${GLSLANG_DIR}/glslang/MachineIndependent/*.cpp)
file(GLOB GLSLANG_PP ${GLSLANG_DIR}/glslang/MachineIndependent/preprocessor/*.cpp)
add_library(gx_glslang STATIC
    ${GLSLANG_MI}
    ${GLSLANG_PP}
    ${GLSLANG_DIR}/glslang/GenericCodeGen/CodeGen.cpp
    ${GLSLANG_DIR}/glslang/GenericCodeGen/Link.cpp
    ${GLSLANG_DIR}/glslang/OSDependent/Unix/ossource.cpp
    ${GLSLANG_DIR}/OGLCompilersDLL/InitializeDll.cpp
    ${GLSLANG_DIR}/SPIRV/GlslangToSpv.cpp
    ${GLSLANG_DIR}/SPIRV/InReadableOrder.cpp
    ${GLSLANG_DIR}/SPIRV/Logger.cpp
    ${GLSLANG_DIR}/SPIRV/SpvBuilder.cpp
    ${GLSLANG_DIR}/SPIRV/SpvPostProcess.cpp
    ${GLSLANG_DIR}/SPIRV/SpvTools.cpp
    ${GLSLANG_DIR}/SPIRV/disassemble.cpp
    ${GLSLANG_DIR}/SPIRV/doc.cpp)
target_include_directories(gx_glslang PUBLIC ${GLSLANG_DIR} ${GLSLANG_GEN})
target_compile_definitions(gx_glslang PUBLIC ENABLE_OPT=0 GLSLANG_OSINCLUDE_UNIX)
target_compile_features(gx_glslang PRIVATE cxx_std_17)
target_compile_options(gx_glslang PRIVATE -w -fvisibility=hidden -ffunction-sections -fdata-sections)

add_library(olbyinefx SHARED metaphor_vk.cpp gx_vk.cpp)
add_dependencies(olbyinefx olbyinefx_shaders)
target_include_directories(olbyinefx PRIVATE ${SHADER_OUT})
target_compile_features(olbyinefx PRIVATE cxx_std_17)
target_compile_options(olbyinefx PRIVATE -Wall -Wextra -Wno-unused-parameter -Wno-missing-field-initializers -fvisibility=hidden)
target_link_libraries(olbyinefx PRIVATE gx_glslang vulkan android nativewindow log)
target_link_options(olbyinefx PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--gc-sections")
