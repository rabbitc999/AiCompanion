package com.rabbitc.aicompanion.core.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** 服务商模型元数据（`GET /models`）。 */
data class RemoteModel(
    val id: String,
    val name: String = "",
    val contextWindow: Int? = null,
    val maxOutputTokens: Int? = null,
    val inputModalities: List<String> = emptyList(),
    val outputModalities: List<String> = emptyList(),
    val effortLevels: List<String> = emptyList(),
    val defaultEffort: String? = null,
    val systemPromptUpdate: String? = null,
    val toolUpdate: String? = null,
) {
    val supportsVision: Boolean get() = inputModalities.contains("image")

    /**
     * 弹框 / 列表里的显示名。标准 OpenAI `/models` 只给 `id`，`name` 是空的；
     * 直接显示 name 会变成一排空白项（看起来像白字看不见），所以回退到 id。
     */
    val displayName: String get() = name.ifBlank { id }

    /** 列表里一行能读完的摘要。 */
    fun summary(): String = buildString {
        append(displayName)
        if (name.isNotBlank() && name != id) append(" · ").append(id)
        contextWindow?.let { append(" · 上下文 ").append(tokens(it)) }
        maxOutputTokens?.let { append(" · 输出 ").append(tokens(it)) }
        if (supportsVision) append(" · 图片")
        if (effortLevels.isNotEmpty()) append(" · effort ").append(effortLevels.joinToString("/"))
    }

    /**
     * 把 token 数格式化为 k/M 单位。
     * @param n 数量
     */
    private fun tokens(n: Int): String = when {
        n >= 1024 * 1024 -> "${"%.1f".format(n / 1024.0 / 1024.0).trimEnd('0').trimEnd('.')}M"
        n >= 1024 -> "${n / 1024}k"
        else -> n.toString()
    }
}

/** 账户余额（`GET /user/balance`）。 */
data class BalanceInfo(
    val available: Boolean,
    val items: List<BalanceItem>,
) {
    data class BalanceItem(
        val currency: String,
        val total: String,
        val granted: String,
        val toppedUp: String,
    )

    /**
     * 生成一行摘要。
     * @return 字符串
     */
    fun summary(): String = if (items.isEmpty()) {
        if (available) "账户余额：可用" else "账户余额：不可用"
    } else {
        items.joinToString("；") {
            "账户余额：${it.symbol()}${it.total}（充值 ${it.symbol()}${it.toppedUp} + 赠金 ${it.symbol()}${it.granted}）"
        }
    }

    /** 服务卡片上只放金额，不铺开充值 / 赠金明细。 */
    fun short(): String = if (items.isEmpty()) {
        if (available) "可用" else "不可用"
    } else {
        items.joinToString(" / ") { "${it.symbol()}${it.total}" }
    }

    /**
     * symbol。
     * @return 字符串
     */
    private fun BalanceItem.symbol(): String = when (currency) {
        "CNY" -> "¥"
        "USD" -> "\$"
        else -> if (currency.isBlank()) "" else "$currency "
    }
}

/**
 * 服务商目录接口。
 *
 * `/models` 是 OpenAI 兼容的通用接口，几乎所有服务商都有；
 * `/user/balance` 是 DeepSeek 风格的账户接口；其他服务商的路径见 ProviderCatalog，
 * 没有公开接口时界面按「不支持」处理即可。
 */
object ProviderApiClient {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * 拉取服务商模型列表。
     * @param baseUrl 服务根地址
     * @param apiKey 接口密钥（仅内存，绝不落盘）
     */
    suspend fun listModels(baseUrl: String, apiKey: String): List<RemoteModel> = withContext(Dispatchers.IO) {
        val body = get(modelsUrl(baseUrl), apiKey)
        val dto = runCatching { json.decodeFromString(ModelListResponse.serializer(), body) }
            .getOrElse { throw AiException.Parse("模型列表解析失败：${it.message}") }
        dto.data.mapNotNull { it.toRemote() }
    }

    /**
     * [balanceUrlOverride] 用于各家余额接口路径不同的情况（例如 Kimi 是 /v1/users/me/balance）。
     * 留空时继续走 DeepSeek 风格的 `/user/balance`，兼容老的自建中转。
     */
    suspend fun fetchBalance(
        baseUrl: String,
        apiKey: String,
        balanceUrlOverride: String? = null,
    ): BalanceInfo = withContext(Dispatchers.IO) {
        val url = balanceUrlOverride?.takeIf { it.isNotBlank() } ?: balanceUrl(baseUrl)
        val body = get(url, apiKey)
        val root = runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrElse { throw AiException.Parse("余额解析失败：${it.message}") }
        when {
            "balance_infos" in root -> {
                val dto = json.decodeFromString(BalanceResponse.serializer(), body)
                BalanceInfo(
                    available = dto.isAvailable ?: true,
                    items = dto.balanceInfos.map {
                        BalanceInfo.BalanceItem(
                            currency = it.currency.orEmpty(),
                            total = it.totalBalance.orEmpty(),
                            granted = it.grantedBalance.orEmpty(),
                            toppedUp = it.toppedUpBalance.orEmpty(),
                        )
                    },
                )
            }
            "data" in root -> {
                // Kimi / Moonshot：{"data":{"available_balance":49.58,"voucher_balance":46.58,"cash_balance":3.0}}
                val dto = json.decodeFromString(MoonshotBalanceResponse.serializer(), body)
                val data = dto.data ?: throw AiException.Parse("余额解析失败：响应没有 data")
                BalanceInfo(
                    available = (data.availableBalance ?: 0.0) > 0,
                    items = listOf(
                        BalanceInfo.BalanceItem(
                            currency = "CNY",
                            total = money(data.availableBalance),
                            granted = money(data.voucherBalance),
                            toppedUp = money(data.cashBalance),
                        ),
                    ),
                )
            }
            else -> throw AiException.Parse("余额解析失败：未知的响应格式")
        }
    }

    /**
     * 格式化金额。
     * @param value 值
     */
    private fun money(value: Double?): String = "%.2f".format(value ?: 0.0)

    /**
     * 读取指定项。
     * @param url 请求地址
     * @param apiKey 接口密钥（仅内存，绝不落盘）
     */
    private fun get(url: String, apiKey: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw classifyHttpError(response.code, body)
            return body
        }
    }

    /** `.../chat/completions`、末尾 `/`、DeepSeek 的 `/v1` 都能收敛到根地址。 */
    private fun root(baseUrl: String): String {
        val base = baseUrl.trim().trimEnd('/').removeSuffix("/chat/completions")
        return if (base.contains("deepseek", ignoreCase = true) && base.endsWith("/v1")) {
            base.removeSuffix("/v1")
        } else {
            base
        }
    }

    /**
     * 拼接模型列表接口地址。
     * @param baseUrl 服务根地址
     */
    fun modelsUrl(baseUrl: String): String {
        val base = root(baseUrl)
        return if (base.endsWith("/models")) base else "$base/models"
    }

    /**
     * 拼接余额接口地址。
     * @param baseUrl 服务根地址
     */
    fun balanceUrl(baseUrl: String): String {
        val base = root(baseUrl)
        return if (base.endsWith("/user/balance")) base else "$base/user/balance"
    }
}

@Serializable
private data class ModelListResponse(val data: List<ModelDto> = emptyList())

@Serializable
private data class ModelDto(
    val id: String = "",
    val name: String? = null,
    @SerialName("context_window") val contextWindow: Int? = null,
    @SerialName("max_output_tokens") val maxOutputTokens: Int? = null,
    @SerialName("input_modalities") val inputModalities: List<String>? = null,
    @SerialName("output_modalities") val outputModalities: List<String>? = null,
    val effort: EffortDto? = null,
    @SerialName("api_capabilities") val apiCapabilities: CapabilitiesDto? = null,
) {
    /**
     * 把 DTO 转换为对外可见的远程模型元数据。
     * @return RemoteModel；id 为空（脏数据）时返回 null
     */
    fun toRemote(): RemoteModel? = id.takeIf { it.isNotBlank() }?.let {
        RemoteModel(
            id = it,
            name = name.orEmpty(),
            contextWindow = contextWindow,
            maxOutputTokens = maxOutputTokens,
            inputModalities = inputModalities.orEmpty(),
            outputModalities = outputModalities.orEmpty(),
            effortLevels = effort?.supportedLevels.orEmpty(),
            defaultEffort = effort?.defaultLevel,
            systemPromptUpdate = apiCapabilities?.anthropicMessages?.systemPromptUpdate,
            toolUpdate = apiCapabilities?.anthropicMessages?.toolUpdate,
        )
    }
}

@Serializable
private data class EffortDto(
    @SerialName("supported_levels") val supportedLevels: List<String> = emptyList(),
    @SerialName("default_level") val defaultLevel: String? = null,
)

@Serializable
private data class CapabilitiesDto(
    @SerialName("anthropic_messages") val anthropicMessages: AnthropicMessagesDto? = null,
)

@Serializable
private data class AnthropicMessagesDto(
    @SerialName("system_prompt_update") val systemPromptUpdate: String? = null,
    @SerialName("tool_update") val toolUpdate: String? = null,
)

@Serializable
private data class BalanceResponse(
    @SerialName("is_available") val isAvailable: Boolean? = null,
    @SerialName("balance_infos") val balanceInfos: List<BalanceDto> = emptyList(),
)

@Serializable
private data class BalanceDto(
    val currency: String? = null,
    @SerialName("total_balance") val totalBalance: String? = null,
    @SerialName("granted_balance") val grantedBalance: String? = null,
    @SerialName("topped_up_balance") val toppedUpBalance: String? = null,
)

@Serializable
private data class MoonshotBalanceResponse(
    val data: MoonshotBalanceDto? = null,
)

@Serializable
private data class MoonshotBalanceDto(
    @SerialName("available_balance") val availableBalance: Double? = null,
    @SerialName("voucher_balance") val voucherBalance: Double? = null,
    @SerialName("cash_balance") val cashBalance: Double? = null,
)
