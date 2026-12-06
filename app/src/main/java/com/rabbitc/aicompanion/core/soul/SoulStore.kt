package com.rabbitc.aicompanion.core.soul

import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.InsightHistoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity

/**
 * 画像洞察的入库逻辑，手动分析 / 自动更新共用。
 *
 * 关键区别：
 * - 手动「立即分析」是用户主动要求，停用的维度也可以重新启用（respectDisabled = false）；
 * - 自动更新必须尊重用户停用（respectDisabled = true），只更新描述，不擅自把维度打开。
 *
 * 描述变化时把旧值写进 insight_history、版本号 +1，保证画像可追溯。
 */
object SoulStore {

    data class ApplyResult(val created: Int, val updated: Int) {
        val changed: Int get() = created + updated
    }

    /** 单条描述上限：超过就是模型没按 60 字要求写，截断兜底。 */
    private const val MAX_DESCRIPTION_CHARS = 120

    suspend fun apply(
        db: AppDatabase,
        companionId: Long,
        raw: List<SoulAnalyzer.RawInsight>,
        validMessageIds: Set<Long>,
        /** true = 用户停用的维度保持停用；手动分析传 false。 */
        respectDisabled: Boolean = true,
    ): ApplyResult {
        if (raw.isEmpty()) return ApplyResult(0, 0)

        // 同一个维度出现多次时以最后一条为准，避免同一轮插出两条
        val deduped = raw.associateBy { it.dimension }.values
        val existing = db.soulInsightDao().getByCompanion(companionId)
        val now = System.currentTimeMillis()
        var created = 0
        var updated = 0

        deduped.forEach { r ->
            if (r.dimension !in SoulAnalyzer.DIMENSIONS) return@forEach
            val description = r.description.trim().take(MAX_DESCRIPTION_CHARS)
            if (description.isBlank()) return@forEach

            val evidence = r.evidence.filter { it in validMessageIds }
            val evidenceJson = "[" + evidence.joinToString(",") + "]"
            val confidence = r.confidence.coerceIn(0.0, 1.0)
            val match = existing.firstOrNull { it.dimension == r.dimension }

            if (match == null) {
                db.soulInsightDao().upsert(
                    SoulInsightEntity(
                        companionId = companionId,
                        dimension = r.dimension,
                        description = description,
                        evidenceMessageIds = evidenceJson,
                        evidenceCount = evidence.size,
                        confidence = confidence,
                        version = 1,
                        enabled = true,
                        updatedAt = now,
                    ),
                )
                created++
            } else if (match.description != description) {
                db.insightHistoryDao().insert(
                    InsightHistoryEntity(
                        insightId = match.id,
                        version = match.version,
                        description = match.description,
                        confidence = match.confidence,
                    ),
                )
                db.soulInsightDao().upsert(
                    match.copy(
                        description = description,
                        evidenceMessageIds = evidenceJson,
                        evidenceCount = evidence.size,
                        confidence = confidence,
                        version = match.version + 1,
                        enabled = if (respectDisabled) match.enabled else true,
                        updatedAt = now,
                    ),
                )
                updated++
            }
        }
        return ApplyResult(created, updated)
    }
}
