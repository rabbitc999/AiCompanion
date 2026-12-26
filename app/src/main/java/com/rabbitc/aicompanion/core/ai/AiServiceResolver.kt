package com.rabbitc.aicompanion.core.ai

import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.security.AndroidApiKeyVault

/** 解析某个角色应使用的 AI 服务端点（角色绑定优先，其次默认服务）。 */
class AiServiceResolver(private val db: AppDatabase) {

    private val vault = AndroidApiKeyVault()

    /**
     * 解析配置。
     * @param companion 角色实体
     */
    suspend fun resolve(companion: CompanionEntity): AiEndpointConfig {
        val provider = if (companion.boundProviderId > 0) {
            db.aiProviderDao().getById(companion.boundProviderId)
        } else {
            db.aiProviderDao().getDefault()
        } ?: throw AiException.BadRequest("尚未配置 AI 服务，请先在「AI 服务」页添加并设为默认")
        return resolveProvider(provider, companion)
    }

    /**
     * 解析默认配置。
     * @return AiEndpointConfig
     */
    suspend fun resolveDefault(): AiEndpointConfig {
        val provider = db.aiProviderDao().getDefault()
            ?: throw AiException.BadRequest("尚未配置 AI 服务，请先在「AI 服务」页添加并设为默认")
        return resolveProvider(provider)
    }

    /** 解析指定服务配置。 */
    private suspend fun resolveProvider(
        provider: com.rabbitc.aicompanion.core.data.db.AiProviderEntity,
        companion: com.rabbitc.aicompanion.core.data.db.CompanionEntity? = null,
    ): AiEndpointConfig {
        val key = if (provider.apiKeyRef.isNotBlank()) vault.decrypt(provider.apiKeyRef).orEmpty() else ""
        if (key.isBlank()) throw AiException.Auth("API Key 未配置或解密失败，请在「AI 服务」页重新填写")
        // 角色级覆盖
        val t = AiPropertyOverride.resolve(
            enabled = companion?.aiOverrideEnabled == true,
            temperature = companion?.aiTemperature ?: -1.0,
            thinkingMode = companion?.aiThinkingMode ?: -1,
            fileParsing = companion?.aiFileParsingOverride ?: -1,
            providerTemperature = provider.temperature,
            providerThinkingMode = provider.thinkingMode,
            providerFileParsing = provider.supportsFileParsing,
        )
        return AiEndpointConfig(
            baseUrl = provider.baseUrl,
            model = provider.model,
            temperature = t.temperature,
            maxOutputTokens = provider.maxOutputTokens,
            apiKey = key,
            thinkingMode = t.thinkingMode,
            supportsVision = provider.supportsVision,
            supportsWebSearch = provider.supportsWebSearch,
            supportsFileParsing = t.fileParsing,
        )
    }
}

/** 角色级 AI 属性覆盖的纯计算，便于单测；-1 表示「跟随服务」。 */
object AiPropertyOverride {
    data class Result(
        val temperature: Double,
        val thinkingMode: Int,
        val fileParsing: Boolean,
    )

    /** 解析配置。 */
    @JvmStatic
    fun resolve(
        enabled: Boolean,
        temperature: Double,
        thinkingMode: Int,
        fileParsing: Int,
        providerTemperature: Double,
        providerThinkingMode: Int,
        providerFileParsing: Boolean,
    ): Result {
        if (!enabled) {
            return Result(providerTemperature, providerThinkingMode, providerFileParsing)
        }
        return Result(
            temperature = if (temperature >= 0) {
                temperature.coerceIn(0.0, OpenAiCompatibleClient.MAX_TEMPERATURE)
            } else {
                providerTemperature
            },
            thinkingMode = if (thinkingMode >= 0) thinkingMode else providerThinkingMode,
            fileParsing = if (fileParsing >= 0) fileParsing == 1 else providerFileParsing,
        )
    }
}
