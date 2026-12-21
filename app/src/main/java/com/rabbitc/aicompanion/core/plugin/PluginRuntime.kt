package com.rabbitc.aicompanion.core.plugin

import android.content.res.AssetManager
import com.luamcu.jni.LuaException
import com.luamcu.jni.LuaState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 单个插件的 Lua 执行容器。
 *
 * 每个插件一个 [LuaState]（全局命名空间隔离、故障互不牵连），所有调用经
 * [dispatcher] 串行到固定后台线程——LuaState 非线程安全，且死循环不能卡 UI。
 * 执行前开安全库子集并设墙钟预算；沙箱与超时由 native 层保证，不靠脚本自觉。
 */
class PluginRuntime(
    val pluginId: String,
    private val assets: AssetManager,
    private val budgetMillis: Long = 30_000L,
) : AutoCloseable {

    companion object {
        /** 所有插件的 state 共用一条线程：即使某插件死循环也不会拖住别的插件。 */
        private val executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "plugin-lua").apply { isDaemon = true }
        }
        val dispatcher: CoroutineDispatcher = executor.asCoroutineDispatcher()

        private val seq = AtomicInteger(0)
    }

    private var state: LuaState? = null
    private val loadedHooks = mutableSetOf<String>()
    private var failedCount = 0

    /**
     * 当前工具调用所属会话 id，供 host_chat_get/set 读取做隔离存储。
     * 所有读写都发生在 plugin-lua 单线程上（dispatch 前后与 Lua 调用同线程），
     * 因此不需要加锁；@Volatile 只是让外部读取可见。
     */
    @Volatile
    private var currentConversationId: Long = -1L

    /** 工具分发前设置会话上下文；host_chat_* 在本次调用内读到同一个值。 */
    fun setConversationId(id: Long) {
        currentConversationId = id
    }

    /**
     * 会话 id。
     * @return 操作结果
     */
    fun conversationId(): Long = currentConversationId

    /** 在插件线程上创建 state、开安全库、设预算。重复调用无副作用。 */
    suspend fun initialize(): Result<Unit> = withContext(dispatcher) {
        runCatching {
            if (state == null) {
                val s = LuaState()
                try {
                    s.openSafeLibs()
                    s.setBudgetMillis(budgetMillis)
                    // 公共库必须在插件脚本之前注入：util/json 供解析上下文用，
                    // require 覆盖后插件才能拆多文件。顺序与源码都在 LuaLibAssets 里统一管。
                    // 即时编译缓存：公共库源码在首个 state 编译成字节码后全进程复用，
                    // 后续插件 state 直接装字节码，跳过重复的解析/编译开销。
                    LuaLibAssets.LIBS.forEach { lib ->
                        val source = LuaLibAssets.source(assets, lib.asset)
                        val bytecode = LuaBytecodeCache.compileCached(s, source, lib.chunkName)
                        s.evalBytes(bytecode, lib.chunkName)
                    }
                    state = s
                } catch (t: Throwable) {
                    s.close()
                    throw t
                }
            }
            Unit
        }
    }

    /** 装载脚本源码（字符串或字节码由 native 自动识别）。 */
    suspend fun load(entrySource: String, chunkName: String = "=$pluginId"): Result<Unit> =
        withContext(dispatcher) {
            runCatching {
                val s = requireState()
                s.evalBytes(entrySource.toByteArray(Charsets.UTF_8), chunkName)
                Unit
            }
        }

    /** 装载预编译字节码 `.luac`（native 的 mode="bt" 同时接受源码与字节码）。 */
    suspend fun loadBytes(bytes: ByteArray, chunkName: String = "=$pluginId"): Result<Unit> =
        withContext(dispatcher) {
            runCatching {
                requireState().evalBytes(bytes, chunkName)
                Unit
            }
        }

    /**
     * 即时编译源码为字节码并装载；编译结果与全进程共享，重复开启插件时跳过解析。
     * 编译与装载都在插件线程内完成，避免跨线程嵌套调度同一 LuaState。
     */
    suspend fun loadCached(source: String, chunkName: String = "=$pluginId"): Result<Unit> =
        withContext(dispatcher) {
            runCatching {
                val s = requireState()
                val bytecode = LuaBytecodeCache.compileCached(s, source, chunkName)
                s.evalBytes(bytecode, chunkName)
                Unit
            }
        }

    /**
     * 调用插件导出的全局钩子。未导出的钩子直接跳过，不抛异常——
     * 加载时用 getGlobal 探测过，避免每个事件都吃一次 LuaException。
     */
    suspend fun callHook(name: String, vararg args: Any?): Result<Any?> =
        withContext(dispatcher) {
            runCatching {
                if (name !in loadedHooks) return@runCatching null
                val s = requireState()
                val first = s.call(name, *args).firstOrNull()
                failedCount = 0
                first
            }.onFailure { t ->
                failedCount++
                if (t is LuaException || t is RuntimeException) {
                    // 连续失败由 PluginManager 决定是否禁用；这里只记录，不擅自关停。
                }
            }
        }

    /** 探测插件导出了哪些钩子，结果缓存起来。 */
    suspend fun detectHooks(names: List<String>): Set<String> = withContext(dispatcher) {
        val s = requireState()
        val found = names.filter { name ->
            runCatching { s.getGlobal(name) != null }.getOrDefault(false)
        }.toSet()
        loadedHooks.clear()
        loadedHooks.addAll(found)
        found
    }

    /** 读插件导出的全局变量（如工具 spec），只在插件线程上访问。 */
    suspend fun getGlobal(name: String): Any? = withContext(dispatcher) {
        requireState().getGlobal(name)
    }

    /**
     * 调用任意导出函数（工具 `spec()` / `handle()`、事件钩子等）。
     * 与 [callHook] 的区别：这里不检查钩子探测缓存，工具函数不在 HOOK_NAMES 里。
     */
    suspend fun call(name: String, vararg args: Any?): Result<Array<out Any?>> =
        withContext(dispatcher) {
            runCatching {
                failedCount = 0
                requireState().call(name, *args)
            }.onFailure { failedCount++ }
        }

    /**
     * 是否注册了钩子。
     * @param name 名称
     */
    fun hasHook(name: String): Boolean = name in loadedHooks

    /**
     * 在插件线程上注册宿主 API。JNI 全局引用与 state 绑定，
     * 注册必须和后续 eval/call 在同一条线程上完成。
     */
    suspend fun registerHost(block: (LuaState) -> Unit): Result<Unit> =
        withContext(dispatcher) {
            runCatching { block(requireState()) }
        }

    val consecutiveFailures: Int get() = failedCount

    /**
     * 校验状态。
     * @return LuaState
     */
    private fun requireState(): LuaState = state ?: error("plugin $pluginId not initialized")

    /** 关闭资源。 */
    override fun close() {
        // close 必须排到插件线程队尾，否则会与正在跑的 call 争抢同一个 state。
        executor.execute {
            state?.close()
            state = null
            loadedHooks.clear()
        }
    }
}
