package com.rabbitc.aicompanion.core.local

import android.content.Context
import java.io.File

/**
 * 本机模型目录的唯一入口。
 *
 * 引擎只认绝对路径，而 `filesDir` 只有 Context 拿得到；后台 Worker 又可能在没打开界面时跑，
 * 所以放在 Application 里初始化一次，别指望各个调用方自己拼路径。
 */
object LocalModels {

    const val DIR_NAME = "models"

    @Volatile
    private var dir: File? = null

    fun init(context: Context) {
        if (dir == null) dir = File(context.applicationContext.filesDir, DIR_NAME)
    }

    fun dir(): File = dir ?: error("LocalModels.init(context) 未调用")

    /** 清单里登记过的文件都在这个目录；找不到就当成没下载。 */
    fun exists(fileName: String): Boolean = File(dir(), fileName).isFile

    /** 取已下载的模型文件；没有就说清楚缺哪个，别让 native 层抛看不懂的错。 */
    fun require(fileName: String): File {
        val spec = ModelCatalog.all.firstOrNull { it.fileName == fileName }
        val file = File(dir(), fileName)
        if (!file.isFile) {
            throw MissingModelException("本机模型「${spec?.displayName ?: fileName}」还没下载")
        }
        // 长度不对说明上次没下完（或系统清了缓存），同样按不可用处理
        if (spec != null && file.length() != spec.sizeBytes) {
            throw MissingModelException("本机模型「${spec.displayName}」文件不完整，请重新下载")
        }
        return file
    }
}

/** 模型文件缺失 / 不完整。消息直接给用户看。 */
class MissingModelException(message: String) : Exception(message)
