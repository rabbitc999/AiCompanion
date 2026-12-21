package com.rabbitc.aicompanion.core.plugin

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 联网搜索的 Kotlin 原生实现。
 *
 * 做成宿主能力而不是服务端 tool，是为了彻底避开 DeepSeek 的
 * `deepseek_web_search` 与 `response_format: json_object` 互斥——
 * 主聊天请求始终带 JSON Output，搜索作为插件工具在 tool_calls 轮里执行，
 * 结果回填给模型生成最终回复。
 *
 * 后端：Bing RSS（免费无 Key，国内 cn.bing.com 可访问）+ Tavily（可选 Key，质量更高）。
 */
object WebSearchClient {

    private const val BING = "https://cn.bing.com/search"
    private const val TAVILY = "https://api.tavily.com/search"
    /** DeepSeek 官方 Search API（Raw JSON，Bearer 复用聊天 Key）。 */
    private const val DEEPSEEK_SEARCH = "https://api.deepseek.com/v1/tools/search"
    private const val MAX_TITLE = 200
    private const val MAX_SNIPPET = 500

    /** Bing RSS：纯 JVM 可测，不依赖网络。 */
    fun bing(client: OkHttpClient, query: String, limit: Int, audit: (String) -> Unit): String {
        val url = "$BING?q=${encode(query)}&format=rss"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "AICompanion/1.0 (web-search plugin)")
            .get().build()
        val body = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return error("Bing HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        audit("web_search bing bytes=${body.length}")
        return buildResults(parseBingRss(body, limit), "bing")
    }

    /** Tavily：JSON API，需要 Key。 */
    fun tavily(
        client: OkHttpClient, apiKey: String, query: String, limit: Int, audit: (String) -> Unit,
    ): String {
        val payload = buildJsonObject {
            put("api_key", apiKey)
            put("query", query)
            put("search_depth", "basic")
            put("max_results", limit)
            put("include_answer", false)
        }.toString()
        val req = Request.Builder()
            .url(TAVILY)
            .header("Content-Type", "application/json; charset=utf-8")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val body = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return error("Tavily HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        audit("web_search tavily bytes=${body.length}")
        val results = parseTavily(body, limit)
        return buildResults(results, "tavily")
    }

    /**
     * DeepSeek 官方 Search API：和聊天同一个 Bearer Key，返回结构化结果。
     *
     * 这是**客户端直接调用**，按成功请求计费（与服务端联网工具不同）。失败时返回
     * `ok=false`，由 [AndroidHostBridge] 自动降级到原来的 Bing / Tavily 逻辑，
     * 用户不用改任何设置也能继续搜。
     */
    fun deepSearch(
        client: OkHttpClient, apiKey: String, query: String, limit: Int, audit: (String) -> Unit,
    ): String {
        if (apiKey.isBlank()) return error("未配置 DeepSeek API Key")
        val payload = buildJsonObject {
            put("query", query.take(128))
            put("count", limit.coerceIn(1, 8))
            put("ori_question", query.take(128))
            put("need_content", true)
        }.toString()
        val req = Request.Builder()
            .url(DEEPSEEK_SEARCH)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json; charset=utf-8")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val body = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return error("DeepSeek HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        val hits = parseDeepSearch(body, limit)
        audit("web_search deepseek bytes=${body.length} hits=${hits.size}")
        return buildResults(hits, "deepseek")
    }

    /** 结果是否非空（auto 后端判断要不要降级）。 */
    fun hasResults(json: String): Boolean = runCatching {
        Json.parseToJsonElement(json).jsonObject["results"]?.jsonArray?.isNotEmpty() == true
    }.getOrDefault(false)

    // ---------- 纯 JVM 可测的解析器 ----------

    /**
     * 解析 Bing RSS 的 `<item>` 列表。手写扫描而非 XML 库，避免 Android 上引额外依赖；
     * 只取 title/link/description 三个字段，足够喂给模型。
     */
    fun parseBingRss(xml: String, limit: Int): List<SearchHit> {
        if (xml.isBlank()) return emptyList()
        val items = ITEM_REGEX.findAll(xml).take(limit.coerceIn(1, 8)).map { it.groupValues[1] }
        return items.mapNotNull { item ->
            val title = tag(item, "title")?.let(::decodeXml)?.take(MAX_TITLE).orEmpty()
            val url = tag(item, "link")?.let(::decodeXml).orEmpty()
            val snippet = tag(item, "description")?.let(::decodeXml)?.take(MAX_SNIPPET).orEmpty()
            if (title.isBlank() || url.isBlank()) null
            else SearchHit(title, url, snippet)
        }.toList()
    }

    /** 解析 Tavily 的 JSON 结果。 */
    fun parseTavily(json: String, limit: Int): List<SearchHit> = runCatching {
        val root = Json.parseToJsonElement(json).jsonObject
        val arr = root["results"]?.jsonArray ?: return emptyList()
        arr.take(limit.coerceIn(1, 8)).mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val title = obj["title"]?.jsonPrimitive?.content.orEmpty().take(MAX_TITLE)
            val url = obj["url"]?.jsonPrimitive?.content.orEmpty()
            val snippet = obj["content"]?.jsonPrimitive?.content.orEmpty().take(MAX_SNIPPET)
            if (title.isBlank() || url.isBlank()) null else SearchHit(title, url, snippet)
        }
    }.getOrDefault(emptyList())

    /**
     * 解析 DeepSeek Search 的 `results`：优先用给模型读的 `summary`，
     * 再退回 `snippet` / `content`，统一成 [SearchHit]。
     */
    fun parseDeepSearch(json: String, limit: Int): List<SearchHit> = runCatching {
        val root = Json.parseToJsonElement(json).jsonObject
        val arr = root["results"]?.jsonArray ?: return emptyList()
        arr.take(limit.coerceIn(1, 8)).mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val title = obj["title"]?.jsonPrimitive?.content.orEmpty().take(MAX_TITLE)
            val url = obj["url"]?.jsonPrimitive?.content.orEmpty()
            val snippet = listOf("summary", "snippet", "content")
                .firstNotNullOfOrNull { key ->
                    obj[key]?.jsonPrimitive?.content?.takeIf(String::isNotBlank)
                }
                .orEmpty()
                .take(MAX_SNIPPET)
            if (title.isBlank() || url.isBlank()) null else SearchHit(title, url, snippet)
        }
    }.getOrDefault(emptyList())

    data class SearchHit(val title: String, val url: String, val snippet: String)

    // ---------- 内部 ----------

    /**
     * 构建结果。
     * @param hits 输入参数 hits
     * @param backend 输入参数 backend
     */
    private fun buildResults(hits: List<SearchHit>, backend: String): String = buildJsonObject {
        put("ok", true)
        put("backend", backend)
        put("results", buildJsonArray {
            hits.forEach { hit ->
                add(buildJsonObject {
                    put("title", hit.title)
                    put("url", hit.url)
                    put("snippet", hit.snippet)
                })
            }
        })
    }.toString()

    /**
     * 生成错误。
     * @param reason 输入参数 reason
     */
    private fun error(reason: String): String = buildJsonObject {
        put("ok", false)
        put("error", reason.take(120))
    }.toString()

    private val ITEM_REGEX = Regex("<item[\\s>](.*?)</item>", RegexOption.DOT_MATCHES_ALL)

    /**
     * 生成标签。
     * @param xml 输入参数 xml
     * @param name 名称
     */
    private fun tag(xml: String, name: String): String? =
        Regex("<$name(?:\\s[^>]*)?>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</$name>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.trim()

    /** 解 XML 实体：Bing RSS 用的是 &amp; / &lt; / &#39; 这类。 */
    fun decodeXml(text: String): String = text
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'")
        .replace("&#39;", "'").replace("&amp;", "&")

    /**
     * 编码。
     * @param query 查询
     */
    private fun encode(query: String): String = query.trim().let { q ->
        val digits = "0123456789ABCDEF"
        buildString {
            q.encodeToByteArray().forEach { b ->
                val v = b.toInt() and 0xFF
                if ((v in 48..57) || (v in 65..90) || (v in 97..122) || v in setOf(45, 95, 46, 126)) {
                    append(v.toChar())
                } else {
                    append('%'); append(digits[v shr 4]); append(digits[v and 15])
                }
            }
        }
    }
}
