package com.rabbitc.aicompanion.core.data

/**
 * 服务商附加能力目录。
 *
 * 这里只放「官方公开可查」的地址，不含任何 API Key：
 * - [rechargeUrl]：浏览器打开的充值 / 账单页。找不到精确充值页时退到控制台账单首页，
 *   登录后在页面内点「充值」即可，绝不放来路不明的第三方链接。
 * - [balanceUrl]：可直接 GET 的余额接口；没有公开接口就留 null，卡片显示「不支持」。
 * - [webSearchApi] / [filesApi]：官方文档地址，留给以后的能力开关与实现参考。
 *
 * 匹配优先看 Base URL 域名（改过显示名也能识别），其次才看预设名称。
 */
data class ProviderCapability(
    val rechargeUrl: String? = null,
    val balanceUrl: String? = null,
    val webSearchApi: String? = null,
    val filesApi: String? = null,
    /** 官方提供独立 ASR 与 TTS 接口，才允许打开通话入口。 */
    val asrApi: String? = null,
    val ttsApi: String? = null,
    val supportsVoiceCall: Boolean = false,
    val note: String = "",
)

object ProviderCatalog {

    private val entries = listOf(
        ProviderCapability(
            rechargeUrl = "https://platform.deepseek.com/top_up",
            balanceUrl = "https://api.deepseek.com/user/balance",
            webSearchApi = "https://api-docs.deepseek.com/zh-cn/guides/web_search",
            filesApi = "https://api.deepseek.com/files",
            asrApi = "https://api.deepseek.com/v1/tools/asr",
            ttsApi = "https://api.deepseek.com/v1/tools/tts",
            supportsVoiceCall = true,
            note = "官方提供独立 ASR / TTS；联网工具 deepseek_web_search / deepseek_read_url 与 JSON Output 互斥。",
        ).withName("DeepSeek", "api.deepseek.com"),
        ProviderCapability(
            rechargeUrl = "https://platform.openai.com/account/billing",
            webSearchApi = "https://api.openai.com/v1/responses",
            filesApi = "https://api.openai.com/v1/files",
            note = "联网搜索 / File Search 属于 Responses API 内置工具，Chat Completions 不能直接用。",
        ).withName("OpenAI", "api.openai.com"),
        ProviderCapability(
            rechargeUrl = "https://aistudio.google.com/apikey",
            webSearchApi = "https://ai.google.dev/gemini-api/docs/grounding",
            filesApi = "https://generativelanguage.googleapis.com/v1beta/files",
            note = "OpenAI 兼容端点不支持 google_search 工具；余额走 Cloud Billing 账户，没有公开 GET 接口。",
        ).withName("Gemini", "generativelanguage.googleapis.com"),
        ProviderCapability(
            rechargeUrl = "https://platform.kimi.com/console/account",
            balanceUrl = "https://api.moonshot.cn/v1/users/me/balance",
            webSearchApi = "https://api.moonshot.cn/v1/tools/search",
            filesApi = "https://api.moonshot.cn/v1/files",
            note = "官方搜索接口 POST /v1/tools/search、/v1/tools/search_pro、/v1/tools/fetch。",
        ).withName("Kimi", "api.moonshot.cn"),
        ProviderCapability(
            rechargeUrl = "https://open.bigmodel.cn/finance/overview",
            balanceUrl = null,
            webSearchApi = "https://open.bigmodel.cn/api/paas/v4/web_search",
            filesApi = "https://open.bigmodel.cn/api/paas/v4/files",
            note = "联网可 POST /api/paas/v4/web_search 或传 {\"type\":\"web_search\"} 工具；余额看财务总览。",
        ).withName("智谱 GLM", "open.bigmodel.cn"),
        ProviderCapability(
            rechargeUrl = "https://usercenter2.aliyun.com/home",
            webSearchApi = "https://help.aliyun.com/zh/model-studio/web-search",
            filesApi = "https://dashscope.aliyuncs.com/compatible-mode/v1/files",
            note = "Chat Completions 用 enable_search + search_options；余额为阿里云账户级，无公开 GET 接口。",
        ).withName("阿里百炼 Qwen", "dashscope.aliyuncs.com"),
        ProviderCapability(
            rechargeUrl = "https://platform.minimaxi.com/",
            note = "控制台内充值；未查到公开余额 API 与独立联网 / Files 文档地址。",
        ).withName("MiniMax", "api.minimax.cn", "api.minimaxi.com"),
        ProviderCapability(
            rechargeUrl = "https://cloud.siliconflow.cn/me/bills",
            note = "账单页内充值；未查到公开余额 API，联网 / Files 无统一内置工具。",
        ).withName("硅基流动", "api.siliconflow.cn"),
        ProviderCapability(
            rechargeUrl = "https://openrouter.ai/credits",
            note = "额度页可充值；余额请走控制台额度页，OpenRouter 未公开简单 GET 余额接口。",
        ).withName("OpenRouter", "openrouter.ai"),
        ProviderCapability(
            rechargeUrl = "https://console.groq.com/",
            filesApi = "https://api.groq.com/openai/v1/files",
            note = "Files API 为 OpenAI 兼容 /openai/v1/files；无公开余额查询接口。",
        ).withName("Groq", "api.groq.com"),
    )

    /** 名称 / 域名 -> 能力，内部匹配用，不暴露可变 Map。 */
    private class Entry(
        val capability: ProviderCapability,
        val names: Set<String>,
        val hosts: Set<String>,
    )

    private fun ProviderCapability.withName(name: String, vararg hosts: String) =
        Entry(this, setOf(name.lowercase()), hosts.map { it.lowercase() }.toSet())

    /**
     * 找不到就返回 null：自定义服务、代理中转、本机模型都不显示充值按钮。
     */
    fun find(name: String, baseUrl: String): ProviderCapability? {
        val host = baseUrl.trim().lowercase()
        return entries.firstOrNull { e -> e.hosts.any(host::contains) }
            ?.capability
            ?: entries.firstOrNull { e -> name.trim().lowercase() in e.names }?.capability
    }

    /** 供设置页 / 测试展示：已知服务商数量。 */
    val size: Int get() = entries.size
}
