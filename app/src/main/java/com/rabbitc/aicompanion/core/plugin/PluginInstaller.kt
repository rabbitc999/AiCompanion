package com.rabbitc.aicompanion.core.plugin

import android.content.Context
import android.net.Uri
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
            val dest = File(root, id)
            if (dest.exists()) dest.deleteRecursively()
            require(sourceRoot.renameTo(dest)) { "安装失败：无法移动目录" }
            cache.delete()
            temp.deleteRecursively()
            // 把开关状态登记进 plugin_state（默认关，用户自己去列表开）
            AppDatabase.get(context).pluginStateDao().put(
                PluginStateEntity(id, false, manifest.version)
            )
            "已导入 ${manifest.name}（默认关闭）"
        }.getOrElse { "导入失败：${it.message}" }
    }
}
