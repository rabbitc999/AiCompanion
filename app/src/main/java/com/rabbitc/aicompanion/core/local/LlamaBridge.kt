package com.rabbitc.aicompanion.core.local

/**
 * llama.cpp 的 JNI 入口。只做转发，不放业务逻辑。
 *
 * 命名必须与 `app/src/main/cpp/llama_jni.cpp` 里的符号一一对应：
 * 本类是 Kotlin `object`，成员编译成实例方法，所以 native 侧第二参数是 jobject（单例实例）。
 */
internal object LlamaBridge {

    init {
        System.loadLibrary("companionllama")
    }

    /** 每吐出一段**完整** UTF-8 文本回调一次；半个汉字的字节会留在 native 侧等下一个 token。 */
    fun interface TokenListener {
        fun onToken(text: String)
    }

    external fun nativeSystemInfo(): String

    /**
     * 返回句柄，0 表示加载失败。
     *
     * [nThreads] 用于逐 token 生成，[nThreadsBatch] 用于预填充，两者最优值不同。
     */
    external fun nativeLoadModel(path: String, nCtx: Int, nThreads: Int, nThreadsBatch: Int): Long

    external fun nativeFreeModel(handle: Long)

    /**
     * 新建取消令牌（0 表示失败），用完必须 [nativeFreeCancelToken]。
     *
     * 为什么不用「引擎级取消位」：聊天、记忆抽取、画像分析可能并发调本机模型，
     * 共享一个标志位时，一次取消会把另一条正在跑的生成也停掉。
     */
    external fun nativeNewCancelToken(): Long

    /** 置取消位，只影响持有该令牌的那一次生成。 */
    external fun nativeCancelToken(token: Long)

    external fun nativeFreeCancelToken(token: Long)

    external fun nativeContextSize(handle: Long): Int

    /**
     * 同步生成。返回 token 数，负数表示失败：
     * -1 句柄无效 / -2 listener 签名不对 / -4 分词失败 / -5 prompt 超过上下文 / -6 解码失败。
     *
     * 原生侧内部有全局锁，多线程调用会排队而不是并发 decode。
     */
    external fun nativeGenerate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float,
        cancelToken: Long,
        lane: Int,
        listener: TokenListener,
    ): Int
}
