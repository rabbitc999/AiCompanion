package com.rabbitc.aicompanion.core.plugin

/**
 * 插件包内的受限 `require`——源码存在 [ASSET] 里，由 [LuaLibAssets] 读取注入。
 *
 * 源码独立成 `.lua` 文件，理由同 [LuaJsonLib]：避免 Kotlin 三引号里的转义坑，
 * 桌面冒烟脚本与 App 注入读同一份，不会出现两份脚本行为不一致。
 *
 * 标准 Lua 的 require 依赖 package.path 和文件系统，插件沙箱里既没有 package 库也不该有文件访问。
 * 这里覆盖全局 require：模块名 `a.b` 映射为包内 `a/b.lua` 或 `a/b/init.lua`，
 * 内容只能来自绑定了 pluginId 的 `host_read_asset`，因此天然不能跨插件读取。
 */
object LuaModuleLoader {
    const val ASSET = "lua/plugin_module_loader.lua"
    const val CHUNK_NAME = "=plugin_module_loader"
}
