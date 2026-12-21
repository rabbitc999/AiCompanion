package com.rabbitc.aicompanion.core.plugin

import android.content.Context
import android.net.Uri
import com.luamcu.jni.LuaState
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/**
 * 从 SAF 选中的 zip 导入插件到 `filesDir/plugins/<id>/`。
 *
 * 解压前做两项校验：条目不能逃逸目标目录；manifest 必须存在且 id 合法。
 * 同 id 直接覆盖（用户导入优先于内置），覆盖前清掉旧目录，避免残留文件。
 */
object PluginInstaller {

    /**
     * 导入期把入口源码即时编译成字节码。
     *
     * 只处理 `.lua` 入口（已是 `.luac` 视为用户自带字节码，原样保留）。编译用一个短命
     * LuaState——编译只解析源码、不执行插件逻辑，无需注入公共库或注册 host_*。
     * 任何异常都降级返回 null 保留源码：字节码加速是优化，不该让一个语法特殊的插件装不上。
     * 模块文件刻意不动：它们经 `host_read_asset` 的 UTF-8 文本通道读取，装二进制会损坏。
     */
    private fun compileEntry(root: File, manifest: PluginManifest): String? {
        val entry = manifest.entry
        if (!entry.endsWith(".lua")) return null
        val source = File(root, entry)
        if (!source.isFile) return null
        return runCatching {
            val bytecode = LuaState().use { lua ->
                lua.compile(source.readText(Charsets.UTF_8), "=$entry")
            }
            val outName = entry.removeSuffix(".lua") + ".luac"
            val out = File(root, outName)
            FileOutputStream(out).use { it.write(bytecode) }
            source.delete()
            outName
        }.onFailure { runCatching { File(root, entry.removeSuffix(".lua") + ".luac").delete() } }
            .getOrNull()
    }

    /**
     * 导入。
     * @param context 上下文
     * @param uri 输入参数 uri
     */
    suspend fun import(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        runCatching {
            val cache = File(context.cacheDir, "plugin-import-${System.currentTimeMillis()}.zip")
            context.contentResolver.openInputStream(uri)!!.use { input ->
                FileOutputStream(cache).use { output -> input.copyTo(output) }
            }
            val root = File(context.filesDir, "plugins")
            root.mkdirs()
            val temp = File(root, ".import-${System.currentTimeMillis()}")
            temp.mkdirs()
            var id = ""
            ZipInputStream(cache.inputStream()).use { zip ->
                var entry: ZipEntry?
                while (zip.nextEntry.also { entry = it } != null) {
                    val name = entry!!.name
                    if (name.startsWith("/") || name.contains("..") || name.contains("\\")) {
                        throw IllegalArgumentException("zip 含非法路径: $name")
                    }
                    val target = File(temp, name)
                    if (entry!!.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { zip.copyTo(it) }
                    }
                    zip.closeEntry()
                }
            }
            val manifestFile = temp.listFiles()?.singleOrNull { it.name == "manifest.json" }
                ?: run {
                    // 兼容 zip 外层多包了一层目录
                    temp.listFiles()?.firstOrNull { it.isDirectory && File(it, "manifest.json").isFile }
                        ?.let { File(it, "manifest.json") }
                }
                ?: throw IllegalArgumentException("zip 里找不到 manifest.json")
            val manifest = PluginManifest.parse(manifestFile.readText(Charsets.UTF_8))
            require(manifest.id.matches(Regex("[a-zA-Z0-9._-]+"))) { "插件 id 非法" }
            id = manifest.id
            val sourceRoot = manifestFile.parentFile!!
            // 导入期即时编译：把入口 .lua 编成 .luac，运行时直接装载字节码，省去首次解析。
            // 只编入口、不编 require 的模块——模块走 host_read_asset 文本通道，二进制会损坏。
            val compiledEntry = compileEntry(sourceRoot, manifest)
            val finalManifest = if (compiledEntry != null) {
                val updated = manifest.copy(entry = compiledEntry)
                manifestFile.writeText(PluginManifest.toJson(updated), Charsets.UTF_8)
                updated
            } else manifest
            val dest = File(root, id)
            if (dest.exists()) dest.deleteRecursively()
            require(sourceRoot.renameTo(dest)) { "安装失败：无法移动目录" }
            cache.delete()
            temp.deleteRecursively()
            // 把开关状态登记进 plugin_state（默认关，用户自己去列表开）
            AppDatabase.get(context).pluginStateDao().put(
                PluginStateEntity(id, false, finalManifest.version)
            )
            "已导入 ${finalManifest.name}（默认关闭）"
        }.getOrElse { "导入失败：${it.message}" }
    }
}
