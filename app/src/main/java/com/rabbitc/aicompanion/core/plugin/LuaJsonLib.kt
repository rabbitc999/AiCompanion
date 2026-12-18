package com.rabbitc.aicompanion.core.plugin

/**
 * 注入每个插件 LuaState 的轻量 JSON 模块——源码存在 [ASSET] 里，由 [LuaLibAssets] 读取注入。
 *
 * 为什么源码放在 assets 而不是 Kotlin 字符串：Lua 脚本用大量反斜杠转义，
 * 塞进三引号字符串后既难读又容易被转义坑；独立 `.lua` 文件可以用桌面 Lua
 * 解释器直接跑，也方便语法高亮和单测，App 里读的是同一份，不会出现两份副本。
 *
 * 为什么需要它：JNI 桥接的 Java→Lua 只支持标量 / 数组，Kotlin 的 JsonElement
 * 传进 Lua 会变成不透明 userdata，插件无法索引。所以宿主与插件之间统一传
 * **JSON 字符串**，插件用本模块在 Lua 侧自己 decode/encode。
 *
 * 只实现数据形态（对象/数组/字符串/数字/bool/null），不实现元表或稀疏数组，
 * 这样行为可预测、也便于在 JVM 上做等价性验证。
 */
object LuaJsonLib {
    const val ASSET = "lua/plugin_json_lib.lua"
    const val CHUNK_NAME = "=plugin_json_lib"
}
