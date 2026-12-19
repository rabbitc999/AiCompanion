package com.rabbitc.aicompanion.core.plugin

import com.luamcu.jni.LuaState
import java.security.MessageDigest

/**
 * 源码 → Lua 字节码的进程级缓存，实现「即时编译一次，后续 state 直接装字节码」。
 *
 * 为什么需要它：每个插件 state 初始化时都要注入同一批公共库（util/json/require），
 * debug 构建的入口也是源码。这些源码在每个 state 里被重复解析/编译——解析是纯 CPU 开销，
 * 与插件逻辑无关。把首次编译产物按内容缓存，之后用 [LuaState.evalBytes] 装载字节码，
 * 跳过解析阶段；release 的入口本来就是构建期编译好的 .luac，不受影响。
 *
 * key 用「chunkName + 源码」的 SHA-256，而不是文件路径：同一份公共库无论从哪个插件 state
 * 注入都命中同一条缓存；源码一改 hash 就变，天然失效，不需要手动清缓存。
 * 字节码格式与 native 引擎严格绑定，但缓存只在进程内，进程重启即清空，不会跨引擎版本残留。
 */
object LuaBytecodeCache {
    /** key → 字节码。编译与读取都发生在插件专用单线程，但用并发 map 兜住任意调用方。 */
    private val cache = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    /**
     * 取缓存的字节码；未命中则即时编译并写缓存。
     *
     * 必须在持有 [lua] 的线程上调用（LuaState 非线程安全）。编译只解析源码、不执行，
     * 所以不会触发插件逻辑，也不吃墙钟预算。
     *
     * @param lua 用于编译的 state（编译产物可由任意 state 装载）
     * @param source Lua 源码文本
     * @param chunkName 报错里的 chunk 名，参与 key 计算
     * @return 可交给 [LuaState.evalBytes] 的字节码
     */
    fun compileCached(lua: LuaState, source: String, chunkName: String): ByteArray {
        val key = cacheKey(source, chunkName)
        cache[key]?.let { return it }
        val bytes = lua.compile(source, chunkName)
        cache[key] = bytes
        return bytes
    }

    /** 供测试与诊断用的纯函数：缓存 key 只由源码内容与 chunk 名决定。 */
    fun cacheKey(source: String, chunkName: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(chunkName.toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(source.toByteArray(Charsets.UTF_8))
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 当前缓存条目数，供审计/测试观察，避免缓存无限增长而无声无息。 */
    val size: Int get() = cache.size

    /** 清空缓存；仅在引擎版本切换等极少数场景需要手动调用。 */
    fun clear() = cache.clear()
}
