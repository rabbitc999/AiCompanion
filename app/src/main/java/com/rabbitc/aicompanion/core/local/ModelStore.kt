package com.rabbitc.aicompanion.core.local

import java.io.File

/**
 * `files/models/` 的读侧：判断哪个模型已就位、占多少空间、怎么删。
 *
 * 只认「文件名 + 精确长度」：长度不对就当没下完（可能是 .part 残留或被系统清过缓存），
 * 不在这里重新算 sha256——那是下载结束时的责任。
 */
class ModelStore(private val modelsDir: File) {

    fun fileOf(spec: LocalModelSpec): File = File(modelsDir, spec.fileName)

    fun partOf(spec: LocalModelSpec): File = File(modelsDir, spec.fileName + ModelDownloader.PART_SUFFIX)

    fun isReady(spec: LocalModelSpec): Boolean = fileOf(spec).let { it.isFile && it.length() == spec.sizeBytes }

    /** 已下载的字节数，用于「继续下载」的提示。 */
    fun downloadedBytes(spec: LocalModelSpec): Long = partOf(spec).let { if (it.exists()) it.length() else 0L }

    fun delete(spec: LocalModelSpec): Boolean {
        val a = fileOf(spec).delete()
        val b = partOf(spec).delete()
        return a || b
    }

    fun readyIds(): Set<String> = ModelCatalog.all.filter { isReady(it) }.map { it.id }.toSet()

    /** 整个目录占用（含 .part），设置页显示「已占用」用。 */
    fun totalBytes(): Long =
        modelsDir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
}
