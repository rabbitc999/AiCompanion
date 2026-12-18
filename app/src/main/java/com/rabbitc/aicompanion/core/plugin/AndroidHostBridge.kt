package com.rabbitc.aicompanion.core.plugin

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.location.LocationRepository
import com.rabbitc.aicompanion.core.security.AndroidApiKeyVault
import com.rabbitc.aicompanion.core.weather.WeatherRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * [HostBridge] 的 Android 实现。
 *
 * 所有方法都从插件专用线程调用：写库投到 IO 协程、HTTP 用同步 OkHttp，
 * 两者都不会阻塞 UI。权限的"声明层"在 HostApi 注册时已门控，这里做的是
 * "执行层"复查——域名白名单、路径逃逸、跳转目标，一样都不能少。
 */
class AndroidHostBridge(
    private val context: Context,
    private val db: AppDatabase,
    private val audit: PluginAudit,
    private val settings: MutableMap<String, String>,
    private val permissions: Set<String>,
    private val scope: CoroutineScope,
    private val pluginRoot: File,
    /** 由 Manager 注入：只允许读取清单声明过的其他插件模块。 */
    private val dependencyReader: (providerPluginId: String, rel: String) -> String? = { _, _ -> null },
    /** 由 Manager 注入：是否来自内置目录。系统能力（如 web_search）只放行内置插件。 */
    private val isBuiltin: Boolean = false,
    /** 由 Manager 注入：跨插件事件的入队口；返回 false 表示队列满 / 拒绝。 */
    private val eventSink: (PluginEvent) -> Boolean = { false },
) : HostBridge {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private var httpCalls = 0

    override fun kvGet(pluginId: String, key: String): String =
        settings[KV_PREFIX + key].orEmpty()

    override fun kvSet(pluginId: String, key: String, value: String) {
        val fullKey = KV_PREFIX + key
        persist(pluginId, fullKey, value, TYPE_KV)
    }

    override fun chatGet(pluginId: String, conversationId: Long, key: String): String =
        settings[chatStorageKey(conversationId, key)].orEmpty()

    override fun chatSet(pluginId: String, conversationId: Long, key: String, value: String) {
        persist(pluginId, chatStorageKey(conversationId, key), value, TYPE_CHAT)
    }

    override fun emit(pluginId: String, topic: String, payload: String, conversationId: Long): Boolean =
        eventSink(PluginEvent(pluginId, topic, payload, conversationId))

    override fun settingChanged(pluginId: String, key: String, value: String) {
        val type = if (value.startsWith("ks:")) "secret" else "string"
        persist(pluginId, key, value, type)
    }

    private fun persist(pluginId: String, key: String, value: String, type: String) {
        settings[key] = value
        scope.launch(Dispatchers.IO) {
            runCatching {
                db.pluginSettingDao().put(
                    PluginSettingEntity(pluginId, key, value, type)
                )
            }.onFailure { audit.log("[$pluginId] persist $key failed: ${it.message}") }
        }
    }

    /** 包内文件只读 + 逃逸检查：realpath 必须仍在本插件目录内。 */
    override fun readAsset(pluginId: String, rel: String): String? {
        if (rel.isBlank() || rel.startsWith("/") || rel.contains("\\") ||
            Regex("^[A-Za-z]:").containsMatchIn(rel) || rel.split("/").contains("..")
        ) return null
        val root = File(pluginRoot, pluginId).canonicalFile
        val target = File(root, rel).canonicalFile
        if (!target.path.startsWith(root.path + File.separator)) return null
        if (!target.isFile || target.length() > MAX_ASSET_BYTES) return null
        return runCatching { target.readText(Charsets.UTF_8) }.getOrNull()
    }

    override fun readModule(providerPluginId: String, rel: String): String? {
        if (!rel.endsWith(".lua") || rel.startsWith("/") || rel.contains("\\") ||
            rel.split("/").contains("..")
        ) return null
        return dependencyReader(providerPluginId, rel)
    }

    override fun http(pluginId: String, reqJson: String): String {
        if (httpCalls >= MAX_HTTP_CALLS) return errorEnvelope("HTTP 调用次数超限")
        val url = pluginHttpRequestUrl(reqJson)
            ?: return errorEnvelope("请求格式非法")
        val host = runCatching { URI(url).host }.getOrNull()
            ?: return errorEnvelope("URL 非法")
        val allowed = permissions.filter { it.startsWith("network:") }
        if (allowed.none { pluginHostAllowed(it, host) }) {
            audit.log("[$pluginId] http denied: $host")
            return errorEnvelope("域名未授权: $host")
        }
        httpCalls++
        return runCatching {
            val req = Json.parseToJsonElement(reqJson).jsonObject
            val method = req["method"]?.toString()?.trim('"')?.uppercase() ?: "GET"
            val body = req["body"]?.toString()?.trim('"')?.takeIf { it.isNotBlank() }
            val builder = Request.Builder().url(url)
            pluginHttpRequestHeaders(reqJson).forEach { (name, value) -> builder.header(name, value) }
            if (body != null) {
                val mediaType = "application/json; charset=utf-8".toMediaType()
                builder.method(method, body.toRequestBody(mediaType))
            } else {
                builder.method(method, null)
            }
            httpClient.newCall(builder.build()).execute().use { response ->
                val bytes = response.body?.bytes() ?: ByteArray(0)
                if (bytes.size > MAX_RESPONSE_BYTES) return@use errorEnvelope("响应过大")
                val text = String(bytes, Charsets.UTF_8).take(MAX_RESPONSE_CHARS)
                audit.log("[$pluginId] http $host ${response.code} ${bytes.size}B")
                buildJsonObject {
                    put("ok", response.isSuccessful)
                    put("status", response.code)
                    put("body", text)
                }.toString()
            }
        }.getOrElse {
            audit.log("[$pluginId] http error: ${it.message}")
            errorEnvelope(it.message ?: "网络错误")
        }
    }

    override fun location(): String = LocationRepository.cachedDescription(context)

    override fun locationJson(): String = LocationRepository.cachedLocationJson(context)

    /** 天气只读缓存：位置关闭返回空串，插件据此不注入，跟以前主程序直读的口径一致。 */
    override fun weather(): String = WeatherRepository.cachedPrompt(context)

    override fun openUrl(url: String): Boolean {
        val parsed = runCatching { URI(url) }.getOrNull() ?: return false
        if (parsed.scheme !in setOf("http", "https")) return false
        return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
    }

    /** 自定义 scheme：先按 manifest 白名单放行，再交给系统；http/https 仍走 openUrl。 */
    override fun openUri(uri: String): Boolean {
        val parsed = runCatching { URI(uri) }.getOrNull() ?: return false
        val scheme = parsed.scheme?.lowercase().orEmpty()
        if (scheme.isEmpty() || scheme in setOf("http", "https")) return false
        if (permissions.none { pluginUriSchemeAllowed(it, scheme) }) {
            audit.log("open_uri denied: $scheme")
            return false
        }
        return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
    }

    override fun launchApp(packageName: String): Boolean {
        if (!packageName.matches(Regex("[a-zA-Z0-9._]+"))) return false
        // Android 11+ 包可见性：manifest 的 <queries> 已声明白名单应用。
        // 这里再用显式 LAUNCHER intent 兜底，即使 getLaunchIntentForPackage 受限制也能拉起。
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: Intent(Intent.ACTION_MAIN).apply {
                setPackage(packageName)
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
        return runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    override fun webSearch(
        pluginId: String, query: String, backend: String,
        apiKey: String, deepseekKey: String, limit: Int,
    ): String {
        // 执行层再校验一次：只有内置目录（builtin_plugins）里的插件能调用。
        // 用户导入的插件即使伪造 manifest 声明也拿不到这个能力。
        if (!isBuiltin) {
            audit.log("[$pluginId] web_search denied: not a builtin plugin")
            return webSearchError("仅内置插件可用")
        }
        if (query.isBlank()) return webSearchError("搜索词为空")
        val count = limit.coerceIn(1, 8)
        val chosen = backend.ifBlank { "auto" }
        audit.log("[$pluginId] web_search backend=$chosen query=${query.take(80)}")

        return runCatching {
            when (chosen) {
                "tavily" -> {
                    if (apiKey.isBlank()) webSearchError("未配置 Tavily Key")
                    else WebSearchClient.tavily(httpClient, apiKey, query, count) { audit.log(it) }
                }
                // DeepSeek Search 优先；不支持 / 无 Key / 无结果时自动回退原来的后端。
                "deepseek", "auto" -> deepSearchWithFallback(
                    pluginId, query, count, deepseekKey, apiKey,
                )
                else -> WebSearchClient.bing(httpClient, query, count) { audit.log(it) }
            }
        }.getOrElse {
            audit.log("[$pluginId] web_search error: ${it.message}")
            webSearchError(it.message ?: "搜索失败")
        }
    }

    /** 先试 DeepSeek Search，失败/空结果再走 Bing，最后可选 Tavily。 */
    private fun deepSearchWithFallback(
        pluginId: String, query: String, count: Int, deepseekKey: String, tavilyKey: String,
    ): String {
        val key = resolveDeepSeekKey(deepseekKey)
        val deep = if (key.isBlank()) {
            audit.log("[$pluginId] deepseek skipped: no key")
            webSearchError("未配置 DeepSeek API Key")
        } else {
            runCatching {
                WebSearchClient.deepSearch(httpClient, key, query, count) { audit.log(it) }
            }.getOrElse {
                audit.log("[$pluginId] deepseek failed: ${it.message}")
                webSearchError(it.message ?: "DeepSeek 搜索失败")
            }
        }
        val deepOk = runCatching {
            Json.parseToJsonElement(deep).jsonObject["ok"]?.jsonPrimitive?.booleanOrNull == true
        }.getOrDefault(false)
        if (deepOk && WebSearchClient.hasResults(deep)) return deep

        audit.log("[$pluginId] deepseek unavailable, fallback to bing")
        val bing = runCatching {
            WebSearchClient.bing(httpClient, query, count) { audit.log(it) }
        }.getOrElse {
            audit.log("[$pluginId] bing failed: ${it.message}")
            webSearchError(it.message ?: "必应搜索失败")
        }
        if (WebSearchClient.hasResults(bing) || tavilyKey.isBlank()) return bing

        audit.log("[$pluginId] bing empty, fallback to tavily")
        return runCatching {
            WebSearchClient.tavily(httpClient, tavilyKey, query, count) { audit.log(it) }
        }.getOrElse { bing }
    }

    /**
     * 插件设置里没填 DeepSeek Key 时，复用当前默认 DeepSeek 服务的 Key，
     * 免得用户为了搜索再抄一遍。只在默认服务确实是 api.deepseek.com 时才复用。
     * 本方法在插件单线程调用，不是 UI 线程，runBlocking 安全。
     */
    private fun resolveDeepSeekKey(explicit: String): String {
        if (explicit.isNotBlank()) return explicit
        return runCatching {
            runBlocking {
                val provider = db.aiProviderDao().getDefault()
                if (provider == null || !provider.baseUrl.contains("api.deepseek.com", true)) {
                    ""
                } else {
                    provider.apiKeyRef.takeIf(String::isNotBlank)
                        ?.let { AndroidApiKeyVault().decrypt(it).orEmpty() }
                        .orEmpty()
                }
            }
        }.getOrDefault("")
    }

    private fun webSearchError(reason: String): String = buildJsonObject {
        put("ok", false)
        put("error", reason.take(120))
    }.toString()

    override fun audit(line: String) = audit.log(line)

    /** 每次事件分发前调用，重置 HTTP 次数预算。 */
    fun resetBudget() {
        httpCalls = 0
    }

    private fun errorEnvelope(reason: String): String = buildJsonObject {
        put("ok", false)
        put("error", reason.take(120))
    }.toString()

    companion object {
        const val KV_PREFIX = "kv."
        const val TYPE_KV = "kv"
        const val TYPE_CHAT = "chat"
        const val MAX_HTTP_CALLS = 3
        const val MAX_ASSET_BYTES = 256 * 1024
        const val MAX_RESPONSE_BYTES = 256 * 1024
        const val MAX_RESPONSE_CHARS = 32_000
        const val HTTP_TIMEOUT_SECONDS = 20L
    }
}
