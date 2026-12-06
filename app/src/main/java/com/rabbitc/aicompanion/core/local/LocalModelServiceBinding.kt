package com.rabbitc.aicompanion.core.local

import com.rabbitc.aicompanion.core.ai.AiProtocol
import com.rabbitc.aicompanion.core.data.db.AppDatabase

/**
 * 本机模型和「AI 服务」表之间的一对一关系。
 *
 * 下载完成后会自动登记一条 `LOCAL_LLAMA` 服务；删除模型时必须把这条服务一起删掉，
 * 否则服务页会留下一个指向不存在模型的假服务，角色还可能继续绑着它。
 */
object LocalModelServiceBinding {

    /** 只认本机协议 + 精确文件名，避免误删同名的云端服务或另一个模型。 */
    internal fun isBoundProvider(protocol: String, model: String, spec: LocalModelSpec): Boolean =
        protocol == AiProtocol.LOCAL_LLAMA && model == spec.fileName

    /** 返回是否真的删掉了服务，方便调用方决定提示文案。 */
    suspend fun unregister(db: AppDatabase, spec: LocalModelSpec): Boolean {
        val providers = db.aiProviderDao()
        val targets = providers.getAll().filter { isBoundProvider(it.protocol, it.model, spec) }
        if (targets.isEmpty()) return false

        val ids = targets.map { it.id }
        val removedDefault = targets.any { it.isDefault }

        // 先解除角色绑定，再删服务；顺序反了会短暂留下脏 id。
        db.companionDao().clearProviderBinding(ids)
        providers.deleteByIds(ids)

        // 默认服务被删了就自动补一个；表里空了就把 default 全清掉，
        // 让 AiServiceResolver 报「尚未配置 AI 服务」而不是查到幽灵 id。
        if (removedDefault || providers.getDefault() == null) {
            val next = providers.getAll().firstOrNull()?.id
            if (next != null) providers.setDefault(next) else providers.setDefault(0L)
        }
        return true
    }
}
