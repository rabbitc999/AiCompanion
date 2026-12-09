package com.rabbitc.aicompanion.core.ai

import com.rabbitc.aicompanion.core.data.ProviderCatalog
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.security.ApiKeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 启动时余额巡检：找出「正在被机器人使用、且余额见底」的 AI 服务。
 *
 * 只查在用的服务（默认服务 + 机器人显式绑定的服务，去重），不查用户加着玩但没绑给任何人的；
 * 单个服务查失败（Key 失效 / 无余额接口 / 网络不通）就跳过，不打扰用户——余额提醒是好心，
 * 不该在断网时弹一堆「查询失败」。判定口径与文案都在 [LowBalanceAlert]，这里只做编排。
 */
object LowBalanceWatcher {

    /** 一条待提醒记录：服务名 + 受影响的机器人名 + 具体余额。 */
    data class LowService(
        val providerName: String,
        val companionNames: List<String>,
        val balanceYuan: Double,
    ) {
        /** 同一服务可能绑了多个机器人，文案里用名字拼出来。 */
        val message: String get() = LowBalanceAlert.warmMessage(companionNames, balanceYuan)
    }

    /**
     * 扫一遍在用的服务，返回余额低于 [LowBalanceAlert.LOW_THRESHOLD_YUAN] 的那些。
     * 结果按余额从少到多排，最急的排前面。
     */
    suspend fun scan(db: AppDatabase, vault: ApiKeyVault): List<LowService> = withContext(Dispatchers.IO) {
        val providers = db.aiProviderDao().getAll()
        if (providers.isEmpty()) return@withContext emptyList()
        val companions = db.companionDao().getAll()
        val defaultProvider = providers.firstOrNull { it.isDefault }

        // 机器人 id → 名字；绑定关系交给纯函数算，得到 服务id → 占用它的机器人id
        val namesById = companions.associate { it.id to it.name }
        val bots = companions.map { LowBalanceAlert.BoundBot(it.id, it.boundProviderId) }
        val inUse = LowBalanceAlert.inUseProviders(bots, defaultProvider?.id ?: 0L)

        val lows = mutableListOf<LowService>()
        for ((providerId, botIds) in inUse) {
            val provider = providers.firstOrNull { it.id == providerId } ?: continue
            val key = provider.apiKeyRef.takeIf { it.isNotBlank() }
                ?.let { vault.decrypt(it) }
                ?.takeIf { it.isNotBlank() }
                ?: continue // 没配 Key：这是配置问题，不是余额问题，不在这里提醒
            val balanceUrl = ProviderCatalog.find(provider.name, provider.baseUrl)?.balanceUrl
            val balance = runCatching {
                ProviderApiClient.fetchBalance(provider.baseUrl, key, balanceUrl)
            }.getOrNull() ?: continue // 查不到就当没这回事，别打扰
            if (!LowBalanceAlert.isLow(balance)) continue
            val yuan = LowBalanceAlert.cnyBalance(balance) ?: continue
            val affected = botIds.mapNotNull { namesById[it] }
            lows += LowService(provider.name, affected, yuan)
        }
        lows.sortBy { it.balanceYuan }
        lows
    }
}
