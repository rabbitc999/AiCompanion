cmake_minimum_required(VERSION 3.22)
project(companionllama C CXX)

# llama.cpp 源码不进仓库（见 .gitignore），由 tools/fetch_llama.sh 拉取到仓库根的 third_party/
set(LLAMA_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/llama.cpp)
if(NOT EXISTS ${LLAMA_DIR}/CMakeLists.txt)
    message(FATAL_ERROR "找不到 llama.cpp：先跑 tools/fetch_llama.sh（或 git clone 到 third_party/llama.cpp）")
endif()

# 只编译推理需要的东西：examples / server / tests 一律关掉，否则构建时间和体积都翻几倍。
# 静态链接进我们自己的 .so，避免额外分发一堆 so。
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
# Android NDK 没有 OpenMP；llamafile/sgemm 的平台判断在 Android 上容易踩坑，关掉
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)

add_subdirectory(${LLAMA_DIR} llama.cpp)

add_library(companionllama SHARED llama_jni.cpp)
target_compile_features(companionllama PRIVATE cxx_std_17)
target_link_libraries(companionllama llama android log)
