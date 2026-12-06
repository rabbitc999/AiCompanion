package com.rabbitc.aicompanion.core.local

import android.util.Log

/**
 * 全局唯一的本机推理引擎。
 *
 * 为什么强制单例：一个 0.6B Q4 模型加载后常驻内存约 400~800 MB，同时开两个实例
 * 在中端机上必然被系统杀掉。切换模型就释放旧的、加载新的。
 *
 * 加锁只保护「加载/释放」这段；**生成由 native 侧的全局锁串行**——聊天、记忆抽取、
 * 画像分析会同时调本机模型，两条线程同时 decode 同一个 ctx 会直接把 ggml abort 掉。
 */
object LocalLlamaEngine {

    private const val TAG = "LocalLlamaEngine"

    private val lock = Any()

    @Volatile
    private var handle: Long = 0L

    @Volatile
    private var loadedPath: String = ""

    /** 加载（或复用）模型，返回句柄。相同路径重复调用不会重复加载。 */
    fun acquire(path: String, contextSize: Int, threads: CpuProfile.Threads = CpuProfile.threads()): Long = synchronized(lock) {
        if (handle != 0L && loadedPath == path) return handle
        releaseLocked()
        Log.i(TAG, "加载模型 $path (n_ctx=$contextSize, threads=${threads.decode}/${threads.batch})")
        val h = LlamaBridge.nativeLoadModel(path, contextSize, threads.decode, threads.batch)
        if (h == 0L) throw MissingModelException("模型加载失败，可能是文件损坏或机型内存不足")
        handle = h
        loadedPath = path
        h
    }

    fun release() = synchronized(lock) { releaseLocked() }

    /** 新建一次生成的取消令牌。 */
    fun newCancelToken(): Long = LlamaBridge.nativeNewCancelToken()

    /** 叫停某一次生成（从别的线程调用是安全的，native 侧是原子标志）。 */
    fun cancel(token: Long) {
        if (token != 0L) LlamaBridge.nativeCancelToken(token)
    }

    fun freeCancelToken(token: Long) {
        if (token != 0L) LlamaBridge.nativeFreeCancelToken(token)
    }

    fun isLoaded(): Boolean = handle != 0L

    fun loadedName(): String = loadedPath.substringAfterLast('/')

    fun contextSize(): Int = handle.takeIf { it != 0L }?.let { LlamaBridge.nativeContextSize(it) } ?: 0

    /** 按大小核给线程：生成用大核数，预填充用全部核心。 */
    fun defaultThreads(): CpuProfile.Threads = CpuProfile.threads()

    private fun releaseLocked() {
        if (handle != 0L) {
            Log.i(TAG, "释放模型 $loadedPath")
            LlamaBridge.nativeFreeModel(handle)
            handle = 0L
            loadedPath = ""
        }
    }
}
