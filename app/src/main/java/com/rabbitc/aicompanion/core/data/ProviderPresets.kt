package com.rabbitc.aicompanion.core.data

/** 内置服务商预设，用户仍可自由填写自定义 Base URL。 */
data class ProviderPreset(
    val name: String,
    val baseUrl: String,
    val defaultModel: String,
)

object ProviderPresets {

    /**
     * 只填官方文档给出的 OpenAI Chat Completions 兼容地址；
     * 模型名用各家当前推荐的通用 / 高性价比档，用户可随时改或用「获取模型列表」重选。
     *
     * 注意：
     * - 充值页 / 余额接口 / 联网与 Files 能力统一在 ProviderCatalog 里维护，预设不等于能力声明。
     * - 阿里百炼新版域名带 WorkspaceId，这里保留仍可用的通用兼容域名。
     * - 部分推理模型输出 thought token，默认最大输出偏小时容易空回复。
     */
    val all = listOf(
        ProviderPreset("DeepSeek", "https://api.deepseek.com", "deepseek-flash"),
        ProviderPreset("OpenAI", "https://api.openai.com/v1", "gpt-6.2-sol"),
        ProviderPreset("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-4-hydrogen"),
        ProviderPreset("Kimi", "https://api.moonshot.cn/v1", "kimi-k3"),
        ProviderPreset("智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-5.3-flash"),
        ProviderPreset("阿里百炼 Qwen", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen3.8-max"),
        ProviderPreset("MiniMax", "https://api.minimax.cn/v1", "MiniMax-M4"),
        ProviderPreset("硅基流动", "https://api.siliconflow.cn/v1", "deepseek-ai/DeepSeek-V3.2"),
        ProviderPreset("OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
        ProviderPreset("Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
    )
}
