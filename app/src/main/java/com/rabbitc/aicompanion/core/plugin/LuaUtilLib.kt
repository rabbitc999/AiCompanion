package com.rabbitc.aicompanion.core.plugin

/**
 * 插件沙箱公共工具库的入口——源码在 [ASSET] 里，由 [LuaLibAssets] 读取注入。
 *
 * 提供 util.text/trim/urlencode/split/round/clamp/map/filter 等高频小函数，
 * 省得每个插件各写一份、行为还不一致。只用沙箱开放的 base/string/table/math，
 * 不依赖 host_*，所以桌面 Lua 解释器能独立跑同一份脚本做单测。
 */
object LuaUtilLib {
    const val ASSET = "lua/plugin_util.lua"
    const val CHUNK_NAME = "=plugin_util_lib"
}
