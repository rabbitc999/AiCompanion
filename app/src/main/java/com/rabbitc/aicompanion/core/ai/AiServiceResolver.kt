package com.rabbitc.aicompanion.core.ai

import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.security.AndroidApiKeyVault

/** 解析某个角色应使用的 AI 服务端点（角色绑定优先，其次默认服务）。 */
class AiServiceResolver(private val db: AppDatabase) {

    private val vault = AndroidApiKeyVault()

    suspend fun resolve(companion: CompanionEntity): AiEndpointConfig {
        val provider = if (companion.boundProviderId > 0) {
            db.aiProviderDao().getById(companion.boundProviderId)
        } else {
            db.aiProviderDao().getDefault()
        } ?: throw AiException.BadRequest("尚未配置 AI 服务，请先在「AI 服务」页添加并设为默认")
        return resolveProvider(provider)
    }

    suspend fun resolveDefault(): AiEndpointConfig {
        val provider = db.aiProviderDao().getDefault()
            ?: throw AiException.BadRequest("尚未配置 AI 服务，请先在「AI 服务」页添加并设为默认")
        return resolveProvider(provider)
    }

    private suspend fun resolveProvider(provider: com.rabbitc.aicompanion.core.data.db.AiProviderEntity): AiEndpointConfig {
        // 本机端点没有 Key：不校验、不解密，模型名就是 files/models 里的文件名
        val local = provider.protocol == AiProtocol.LOCAL_LLAMA
        val key = if (provider.apiKeyRef.isNotBlank()) vault.decrypt(provider.apiKeyRef).orEmpty() else ""
        if (!local && key.isBlank()) throw AiException.Auth("API Key 未配置或解密失败，请在「AI 服务」页重新填写")
        return AiEndpointConfig(
            baseUrl = provider.baseUrl,
            model = provider.model,
            temperature = provider.temperature,
            maxOutputTokens = provider.maxOutputTokens,
            streaming = provider.streaming,
            apiKey = key,
            thinkingMode = provider.thinkingMode,
            // 本机模型不支持视觉 / 联网 / 服务商文件解析：这些能力都走云端口径
            supportsVision = if (local) false else provider.supportsVision,
            supportsWebSearch = if (local) false else provider.supportsWebSearch,
            supportsFileParsing = if (local) false else provider.supportsFileParsing,
            protocol = provider.protocol,
        )
    }
}
