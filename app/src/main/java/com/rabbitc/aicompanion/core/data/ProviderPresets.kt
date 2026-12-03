package com.rabbitc.aicompanion.core.data

/** 内置服务商预设，用户仍可自由填写自定义 Base URL。 */
data class ProviderPreset(
    val name: String,
    val baseUrl: String,
    val defaultModel: String,
)

object ProviderPresets {
    val all = listOf(
        ProviderPreset("DeepSeek", "https://api.deepseek.com", "deepseek-flash"),
    )
}
