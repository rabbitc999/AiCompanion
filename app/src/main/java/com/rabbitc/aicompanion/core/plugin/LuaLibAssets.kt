package com.rabbitc.aicompanion.core.plugin

import android.content.res.AssetManager

/**
 * 注入插件 LuaState 的公共库清单——源码都在 `assets/lua/`，这里只管「读哪几份、按什么顺序注入」。
 *
 * 为什么收敛成一处：注入顺序有语义（util 不依赖别人但要先给，require 覆盖必须在
 * 插件脚本之前），散在 PluginRuntime 里每加一个库就要改一行初始化逻辑。这里按
 * [LIBS] 顺序注入，新增库只加一行常量；每段源码进程内读一次后缓存。
 */
object LuaLibAssets {
    /** 一份待注入脚本：资产路径、Lua 报错里的 chunk 名。 */
    data class Lib(val asset: String, val chunkName: String)

    /** 顺序即依赖顺序；util/json 彼此独立，require 必须在最后（插件脚本才会用到）。 */
    val LIBS: List<Lib> = listOf(
        Lib(LuaUtilLib.ASSET, LuaUtilLib.CHUNK_NAME),
        Lib(LuaJsonLib.ASSET, LuaJsonLib.CHUNK_NAME),
        Lib(LuaModuleLoader.ASSET, LuaModuleLoader.CHUNK_NAME),
    )

    private val cache = mutableMapOf<String, String>()

    /** 读入 assets 里的 Lua 源码；重复调用返回缓存，避免每个插件 state 都读一次文件。 */
    @Synchronized
    fun source(assets: AssetManager, asset: String): String =
        cache.getOrPut(asset) {
            assets.open(asset).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
}
