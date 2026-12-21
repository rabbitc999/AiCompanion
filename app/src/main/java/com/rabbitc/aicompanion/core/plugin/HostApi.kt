package com.rabbitc.aicompanion.core.plugin

import com.luamcu.jni.LuaFunction
import com.luamcu.jni.LuaState
import com.rabbitc.aicompanion.core.security.ApiKeyVault
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * 一条跨插件事件。事件总线采用异步队列：[source] 插件 emit 后只入队，
 * 由 Manager 在安全点 drain 并逐个投递给订阅 `on_event` 的插件，绝不在 Lua 调用栈内同步回调。
 */
data class PluginEvent(
    val source: String,
    val topic: String,
    val payload: String,
    val conversationId: Long,
)

/**
 * 宿主能力的同步桥接面。
 *
 * 全部方法在插件专用线程上被调用，实现方不得做阻塞 UI 的操作；
 * 需要写库时由实现方投到自己的协程作用域，不阻塞 Lua 调用栈。
 */
interface HostBridge {
    /** 插件私有 KV（非敏感），key 在框架里加 `kv.` 前缀后落在 plugin_settings。 */
    fun kvGet(pluginId: String, key: String): String
    /**
     * 写入插件 KV 存储。
     * @param pluginId 输入参数 pluginId
     * @param key 键名
     * @param value 值
     */
    fun kvSet(pluginId: String, key: String, value: String)

    /**
     * 会话隔离的私有存储：同一插件在不同会话里读写互不影响。
     * key 在框架里加 `chat.<conversationId>.` 前缀后落在 plugin_settings。
     * [conversationId] 为 -1（非会话上下文，如 on_timer / 桌面测试）时退化为固定分区，
     * 保证调用不崩、又能和真实会话分开。
     */
    fun chatGet(pluginId: String, conversationId: Long, key: String): String
    /**
     * 写入会话级 KV。
     * @param pluginId 输入参数 pluginId
     * @param conversationId 会话 id
     * @param key 键名
     * @param value 值
     */
    fun chatSet(pluginId: String, conversationId: Long, key: String, value: String)

    /** 设置项变更（含 secret 密文引用），写库并同步内存缓存。 */
    fun settingChanged(pluginId: String, key: String, value: String)

    /** 只读包内文件；实现方必须做路径逃逸检查，返回 null 表示拒绝或不存在。 */
    fun readAsset(pluginId: String, rel: String): String?

    /** 读取清单声明过的其他插件 Lua 模块；未声明或路径越界返回 null。 */
    fun readModule(providerPluginId: String, rel: String): String?

    /** HTTP 请求；实现方负责域名白名单、次数/体积上限与超时。 */
    fun http(pluginId: String, reqJson: String): String

    /**
     * 联网搜索（Kotlin 原生实现，Lua 只做桥接）。
     * 仅内置系统插件可调用：声明层看 `system:web_search` 权限，执行层再校验插件来源。
     * [backend] deepseek / bing / tavily / auto；[apiKey] 给 tavily，
     * [deepseekKey] 给 DeepSeek Search（留空时执行层会复用当前默认 DeepSeek 服务的 Key）。
     * 返回 JSON 字符串（ok / results[] / error）。
     */
    fun webSearch(
        pluginId: String, query: String, backend: String,
        apiKey: String, deepseekKey: String, limit: Int,
    ): String

    /** 当前位置描述，只读缓存；未开启或过期返回空串。 */
    fun location(): String

    /** 结构化位置快照（JSON）：描述 + GPS 坐标 + 城市中心 + 更新时间。 */
    fun locationJson(): String

    /**
     * 天气提示词文本（实况 + 3 天预报，或「没取到」兜底）。
     *
     * 只读缓存，不在这里等网络。天气跟着位置走，所以和位置共用 `location` 权限；
     * 位置关闭时返回空串，插件据此决定不注入，避免凭常识编天气。
     */
    fun weather(): String
    /**
     * 打开网址。
     * @param url 请求地址
     */
    fun openUrl(url: String): Boolean
    /**
     * 打开外部 URI。
     * @param uri 输入参数 uri
     */
    fun openUri(uri: String): Boolean
    /**
     * 启动应用。
     * @param packageName 输入参数 packageName
     */
    fun launchApp(packageName: String): Boolean

    /** 审计一行；实现方负责截断与落盘。 */
    fun audit(line: String)

    /**
     * 发布一条跨插件事件（异步入队，不在此处回调任何插件）。
     * 实现方把事件放进 Manager 级共享队列，[conversationId] 用于会话隔离分发。
     * 返回是否成功入队（队列满 / 参数非法时 false）。
     */
    fun emit(pluginId: String, topic: String, payload: String, conversationId: Long): Boolean
}

/**
 * 注册给 Lua 的宿主函数（`host_*`）。
 *
 * 只注册 manifest 声明过权限的 API：没声明的函数根本不进 Lua 全局表，
 * 脚本调用即 `attempt to call a nil value`，权限门控在能力面就不存在。
 *
 * 跨边界只传标量 / JSON 字符串：JNI 不支持 Map，Lua table 回 Java 只取数组部分。
 * 插件内部用注入的 `json` 模块在 Lua 侧解包上下文。
 */
class HostApi(
    private val lua: LuaState,
    private val pluginId: String,
    private val permissions: Set<String>,
    /** 与 PluginManager 共享的设置缓存，secret 项存 `ks:` 引用。 */
    private val settings: MutableMap<String, String>,
    private val vault: ApiKeyVault,
    private val bridge: HostBridge,
    private val moduleDependencies: List<PluginModuleDependency> = emptyList(),
    /**
     * 当前工具调用所属会话 id 的提供者。工具分发前由 PluginManager 更新，
     * Lua 侧调 host_chat_* 时读取；非会话上下文返回 -1。默认 -1 便于纯 JVM 测试。
     */
    private val conversationIdProvider: () -> Long = { -1L },
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** 按权限注册。必须在脚本装载前调用。 */
    fun register() {
        lua.register("host_json_encode", LuaFunction { args ->
            arrayOf(runCatching { json.parseToJsonElement(stringArg(args, 0)).toString() }
                .getOrElse { "null" })
        })
        lua.register("host_json_decode", LuaFunction { args ->
            arrayOf(runCatching { json.parseToJsonElement(stringArg(args, 0)).toString() }
                .getOrElse { "null" })
        })
        // 插件日志：多参数拼接 + debug/info/warn/error 级别，统一写进审计日志页。
        // 首参数是级别名时按级别解析，否则整段按 INFO；敏感值绝不能打到这里。
        lua.register("host_log", LuaFunction { args ->
            bridge.audit(PluginLog.format(pluginId, args.toList()))
            emptyArray()
        })
        listOf("debug", "info", "warn", "error").forEach { level ->
            lua.register("host_$level", LuaFunction { args ->
                bridge.audit(PluginLog.format(pluginId, listOf(level) + args.toList()))
                emptyArray()
            })
        }
        lua.register("host_now", LuaFunction { arrayOf(Instant.now().toString()) })
        // 毫秒时间戳：插件做限流 / 缓存 TTL 用，避免 Lua 侧没有 os.time 还要解析 ISO。
        lua.register("host_millis", LuaFunction { arrayOf(System.currentTimeMillis().toString()) })
        // 本地日期/时间：日期与时刻类插件需要设备时区，不能只给 UTC 的 host_now。
        lua.register("host_today", LuaFunction { arrayOf(LocalDate.now().toString()) })
        lua.register("host_time", LuaFunction { arrayOf(LocalTime.now().withNano(0).toString()) })
        lua.register("host_setting", LuaFunction { args ->
            arrayOf(settings[stringArg(args, 0)].orEmpty())
        })

        // 包内文件天然限本包：注册时绑定 pluginId，Lua 侧传不进别人的 id。
        lua.register("host_read_asset", LuaFunction { args ->
            val rel = stringArg(args, 0)
            val content = bridge.readAsset(pluginId, rel)
            if (content == null) {
                bridge.audit("[$pluginId] read_asset denied: ${rel.take(120)}")
                arrayOf<Any?>()
            } else {
                arrayOf<Any?>(content)
            }
        })

        // 跨插件模块：清单没声明的 provider/path 直接拒绝，审计留痕。
        if (moduleDependencies.isNotEmpty()) {
            lua.register("host_read_module", LuaFunction { args ->
                val provider = stringArg(args, 0)
                val rel = stringArg(args, 1)
                val allowed = moduleDependencies.any { dep ->
                    dep.plugin == provider && rel in dep.modules
                }
                if (!allowed) {
                    bridge.audit("[$pluginId] read_module denied: $provider/$rel")
                    arrayOf<Any?>()
                } else {
                    val content = bridge.readModule(provider, rel)
                    if (content == null) {
                        bridge.audit("[$pluginId] read_module missing: $provider/$rel")
                        arrayOf<Any?>()
                    } else {
                        arrayOf<Any?>(content)
                    }
                }
            })
        }

        if ("storage" in permissions) {
            lua.register("host_kv_get", LuaFunction { args ->
                arrayOf(bridge.kvGet(pluginId, stringArg(args, 0)))
            })
            lua.register("host_kv_set", LuaFunction { args ->
                bridge.kvSet(pluginId, stringArg(args, 0), stringArg(args, 1).take(MAX_KV_CHARS))
                emptyArray()
            })
            // 会话隔离存储：key 由框架按 pluginId + 当前 conversationId 分区，
            // 插件只需给业务 key（如棋局状态），不同角色 / 会话互不串数据。
            lua.register("host_chat_get", LuaFunction { args ->
                arrayOf(bridge.chatGet(pluginId, conversationIdProvider(), stringArg(args, 0)))
            })
            lua.register("host_chat_set", LuaFunction { args ->
                bridge.chatSet(
                    pluginId, conversationIdProvider(),
                    stringArg(args, 0), stringArg(args, 1).take(MAX_KV_CHARS),
                )
                emptyArray()
            })
        }

        if ("secret" in permissions) {
            lua.register("host_secret_get", LuaFunction { args ->
                val ref = settings[stringArg(args, 0)].orEmpty()
                arrayOf(ref.takeIf { it.startsWith("ks:") }?.let { vault.decrypt(it) }.orEmpty())
            })
            lua.register("host_secret_set", LuaFunction { args ->
                val key = stringArg(args, 0)
                val encrypted = vault.encrypt(stringArg(args, 1))
                settings[key] = encrypted
                bridge.settingChanged(pluginId, key, encrypted)
                emptyArray()
            })
            lua.register("host_secret_has", LuaFunction { args ->
                arrayOf(settings[stringArg(args, 0)]?.startsWith("ks:") == true)
            })
        }

        if (hasNetworkPermission()) {
            lua.register("host_http", LuaFunction { args ->
                arrayOf(bridge.http(pluginId, stringArg(args, 0)))
            })
        }

        // 联网搜索是内置系统能力：manifest 必须显式声明 system:web_search，
        // 且 bridge 执行层还会再校验插件确实来自内置目录（防用户插件伪造权限）。
        if ("system:web_search" in permissions) {
            lua.register("host_web_search", LuaFunction { args ->
                val req = runCatching {
                    Json.parseToJsonElement(stringArg(args, 0)).jsonObject
                }.getOrNull()
                val query = req?.get("query")?.jsonPrimitive?.content.orEmpty()
                val backend = req?.get("backend")?.jsonPrimitive?.content.orEmpty()
                val apiKey = req?.get("api_key")?.jsonPrimitive?.content.orEmpty()
                val deepseekKey = req?.get("deepseek_key")?.jsonPrimitive?.content.orEmpty()
                val limit = req?.get("limit")?.jsonPrimitive?.content?.toIntOrNull() ?: 5
                arrayOf(bridge.webSearch(pluginId, query, backend, apiKey, deepseekKey, limit))
            })
        }

        if ("location" in permissions) {
            lua.register("host_location", LuaFunction { arrayOf(bridge.location()) })
            lua.register("host_location_json", LuaFunction { arrayOf(bridge.locationJson()) })
            lua.register("host_weather", LuaFunction { arrayOf(bridge.weather()) })
        }

        if ("open_url" in permissions) {
            lua.register("host_open_url", LuaFunction { args ->
                arrayOf(bridge.openUrl(stringArg(args, 0)))
            })
        }

        if ("launch_app" in permissions) {
            lua.register("host_launch_app", LuaFunction { args ->
                arrayOf(bridge.launchApp(stringArg(args, 0)))
            })
        }

        // 自定义 scheme 跳转（如 amapuri://、weixin://），按 manifest 的 open_uri:<scheme> 白名单放行。
        if (permissions.any { it.startsWith("open_uri:") }) {
            lua.register("host_open_uri", LuaFunction { args ->
                arrayOf(bridge.openUri(stringArg(args, 0)))
            })
        }

        // 跨插件事件总线：只入队、不在此回调任何插件（单线程 LuaState 重入会死锁）。
        // 需要 manifest 声明 events 权限；payload 限长，防止一条事件撑爆队列。
        if ("events" in permissions) {
            lua.register("host_emit", LuaFunction { args ->
                val topic = stringArg(args, 0).take(64)
                val payload = stringArg(args, 1).take(MAX_EVENT_PAYLOAD_CHARS)
                arrayOf(
                    topic.isNotBlank() && bridge.emit(
                        pluginId, topic, payload, conversationIdProvider(),
                    ),
                )
            })
        }
    }

    /** manifest 里的 `network:域名` 只要有一条就开放 host_http，具体域名由 bridge 校验。 */
    private fun hasNetworkPermission(): Boolean = permissions.any { it.startsWith("network:") }

    /**
     * 读取字符串参数。
     * @param args 输入参数 args
     * @param index 下标
     */
    private fun stringArg(args: Array<Any?>, index: Int): String =
        (args.getOrNull(index) as? String).orEmpty()

    companion object {
        const val MAX_KV_CHARS = 8_000
        const val MAX_EVENT_PAYLOAD_CHARS = 4_000
    }
}

/**
 * 从 HTTP 请求的 JSON 里取 url，纯 JVM 可测。
 *
 * 返回 null 表示请求格式非法，bridge 应直接收敛成 PLUGIN_ERROR 信封。
 */
fun pluginHttpRequestUrl(reqJson: String): String? = runCatching {
    val el = Json.parseToJsonElement(reqJson).jsonObject
    el["url"]?.jsonPrimitive?.content?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
}.getOrNull()

/**
 * 会话隔离存储的落库 key：`chat.<conversationId>.<key>`。
 *
 * 为什么要拼 conversationId：插件全局 KV 会让不同角色 / 会话共用同一份数据，
 * 棋局进度这类"一会话一局"的状态必须隔离。抽成纯函数便于单测分区不串。
 * [conversationId] 为 -1 时用 `none` 分区，与非会话上下文隔离。
 */
fun chatStorageKey(conversationId: Long, key: String): String {
    val scope = if (conversationId < 0) "none" else conversationId.toString()
    return "chat.$scope.$key"
}

/**
 * 允许插件设置少量安全请求头，目前只放行 User-Agent / Accept-Language / Accept。
 * Nominatim 公共 API 要求可识别的 User-Agent，OkHttp 默认 UA 不合格；
 * 这里禁止 Authorization / Host / Cookie 等敏感头，避免插件借桥接层透传凭据。
 */
fun pluginHttpRequestHeaders(reqJson: String): Map<String, String> = runCatching {
    val headers = Json.parseToJsonElement(reqJson).jsonObject["headers"]?.jsonObject
        ?: return@runCatching emptyMap()
    val allowed = setOf("user-agent", "accept-language", "accept")
    headers.keys.filter { it.lowercase() in allowed }.take(8).associate { key ->
        key to headers.getValue(key).jsonPrimitive.content.take(256)
    }
}.getOrElse { emptyMap() }

/** 自定义 scheme 白名单判定：manifest 写 `open_uri:amapuri`，只放行对应 scheme。纯 JVM 可测。 */
fun pluginUriSchemeAllowed(permission: String, scheme: String): Boolean {
    if (!permission.startsWith("open_uri:")) return false
    return permission.removePrefix("open_uri:").equals(scheme, ignoreCase = true)
}

/** 域名白名单判定：精确匹配或 `*.example.com` 后缀匹配。纯 JVM 可测。 */
fun pluginHostAllowed(permission: String, host: String): Boolean {
    if (!permission.startsWith("network:")) return false
    val pattern = permission.removePrefix("network:").lowercase()
    val lower = host.lowercase()
    return when {
        pattern == "*" -> true
        pattern.startsWith("*.") -> {
            val suffix = pattern.removePrefix("*.")
            lower == suffix || (lower.endsWith(".$suffix") &&
                lower.removeSuffix(".$suffix").let { it.isNotEmpty() && !it.contains('.') })
        }
        else -> pattern == lower
    }
}
