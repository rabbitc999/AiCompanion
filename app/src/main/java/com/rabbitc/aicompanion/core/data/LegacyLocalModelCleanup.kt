package com.rabbitc.aicompanion.core.data

import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import java.io.File

/**
 * 老版本遗留本机模型的自动清理。
 *
 * 本机模型功能整体删除后，升级上来的老设备可能还留着两样东西：
 * `files/models/` 下几百 MB 到 1GB 的 gguf 文件，以及 `ai_providers` 表里登记的
 * `LOCAL_LLAMA` 服务（角色可能还绑着它）。两种残留不清理的话，前者白占空间，
 * 后者会让服务页出现一个点不动的幽灵卡片、角色发消息直接失败。
 *
 * 清理放在冷启动时跑，和 [ConversationConsolidator] 一样放在 Application 的
 * IO 作用域里：不依赖任何页面被打开，且幂等，可以每次启动都跑一遍。
 */
object LegacyLocalModelCleanup {

    /** 老服务写进 ai_providers 的协议值；功能删掉后只用来认遗留行，不再是可用协议。 */
    internal const val LEGACY_PROTOCOL = "LOCAL_LLAMA"

    /** 老模型目录名，在 filesDir 下。 */
    internal const val MODELS_DIR = "models"

    /**
     * 挑出要删的服务行。只认协议值，按 id 精确匹配；
     * 云端服务即使名字叫「本机模型」也不动。
     */
    internal fun targets(providers: List<AiProviderEntity>): List<AiProviderEntity> =
        providers.filter { it.protocol == LEGACY_PROTOCOL }

    /**
     * 删掉本机服务后应该把默认服务指向谁。
     *
     * 返回 null 表示默认没被删、保持原样；否则返回一个 id（0 = 表里已经没有服务，
     * 把默认清零，让 `AiServiceResolver` 报「尚未配置 AI 服务」而不是查到幽灵 id）。
     */
    internal fun nextDefault(
        providers: List<AiProviderEntity>,
        removedIds: Set<Long>,
    ): Long? {
        val removedDefault = providers.any { it.id in removedIds && it.isDefault }
        if (!removedDefault && providers.any { it.isDefault && it.id !in removedIds }) return null
        return providers.firstOrNull { it.id !in removedIds }?.id ?: 0L
    }

    /**
     * 清掉遗留的本机服务和角色绑定。返回是否真的删到服务。
     *
     * 顺序和原来的注销逻辑一致：先解除角色绑定再删服务，避免中途留下脏 id。
     */
    suspend fun purgeProviders(db: AppDatabase): Boolean {
        val providers = db.aiProviderDao().getAll()
        val removed = targets(providers)
        if (removed.isEmpty()) return false

        val ids = removed.map { it.id }
        db.companionDao().clearProviderBinding(ids)
        db.aiProviderDao().deleteByIds(ids)
        nextDefault(providers, ids.toSet())?.let { db.aiProviderDao().setDefault(it) }
        return true
    }

    /**
     * 删掉 `files/models/` 整个目录（含没下完的 `.part` 文件）。
     *
     * 模型文件动辄几百 MB，删目录比逐个文件删简单；目录不存在就什么都不做，
     * 因此每次冷启动调用都是安全的。
     */
    fun purgeModelFiles(filesDir: File): Boolean {
        val dir = File(filesDir, MODELS_DIR)
        if (!dir.exists()) return false
        return dir.deleteRecursively()
    }
}
