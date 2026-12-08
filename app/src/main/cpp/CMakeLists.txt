cmake_minimum_required(VERSION 3.22.1)
project(aicompanion_lua)

# LUA-HAL 作为 vendored 依赖放在 third_party/LUA-HAL（不进 git，靠用户自行放置）。
# 这里只编静态核心 + JNI 桥接，不编 CLI/测试，避免桌面工具链混进 Android。
set(LUA_HAL_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/LUA-HAL")

file(GLOB LUA_HAL_SOURCES CONFIGURE_DEPENDS "${LUA_HAL_ROOT}/Source/*.c")
list(REMOVE_ITEM LUA_HAL_SOURCES
        "${LUA_HAL_ROOT}/Source/lua_cli.c"
        "${LUA_HAL_ROOT}/Source/lua_compiler.c")

add_library(lua_mcu STATIC ${LUA_HAL_SOURCES})
target_include_directories(lua_mcu PUBLIC "${LUA_HAL_ROOT}/Include")
set_target_properties(lua_mcu PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_compile_options(lua_mcu PRIVATE -Wno-unused-result)

# JNI 桥接（含安全库子集与指令预算 hook）。
add_library(lua_hal_jni SHARED "${LUA_HAL_ROOT}/jni/native/lua_hal_jni.c")
target_link_libraries(lua_hal_jni lua_mcu)
