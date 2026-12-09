package com.rabbitc.aicompanion.core.soul

import com.rabbitc.aicompanion.core.common.TextBigrams
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.InsightHistoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import kotlin.math.abs

/**
 * 画像洞察的入库逻辑，手动分析 / 自动更新共用。
 *
 * 关键口径：
 * - 无论手动还是自动，都**不擅自把用户停用的维度重新打开**——「标记不准确」必须一直有效，
 *   要恢复只能用户自己点启用。respectDisabled 参数保留兼容旧调用，语义已统一。
 * - 描述变化时把旧值写进 insight_history、版本号 +1，保证画像可追溯；
 *   证据或置信度变了也要落库（原来只在描述变化时写，导致依据条数永远冻结在第一次）。
 * - 同一批结果里跨维度重复的事实只留置信度最高的一条，避免七个维度说同一句话。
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
        /** 兼容旧调用；现在无论取值如何都不会重新启用用户停用的维度。 */
        respectDisabled: Boolean = true,
    ): ApplyResult {
        if (raw.isEmpty()) return ApplyResult(0, 0)

        // 同一个维度出现多次时以最后一条为准，再跨维度并掉重复事实
        val deduped = dropRedundantDimensions(raw.associateBy { it.dimension }.values)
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
            } else {
                val descriptionChanged = match.description != description
                val evidenceChanged = match.evidenceMessageIds != evidenceJson ||
                    match.evidenceCount != evidence.size
                val confidenceChanged = abs(match.confidence - confidence) > 1e-6
                if (descriptionChanged || evidenceChanged || confidenceChanged) {
                    if (descriptionChanged) {
                        db.insightHistoryDao().insert(
                            InsightHistoryEntity(
                                insightId = match.id,
                                version = match.version,
                                description = match.description,
                                confidence = match.confidence,
                            ),
                        )
                    }
                    db.soulInsightDao().upsert(
                        match.copy(
                            description = description,
                            evidenceMessageIds = evidenceJson,
                            evidenceCount = evidence.size,
                            confidence = confidence,
                            version = if (descriptionChanged) match.version + 1 else match.version,
                            // 用户停用过的维度永远保持停用；只有用户自己点启用才恢复
                            enabled = match.enabled,
                            updatedAt = now,
                        ),
                    )
                    updated++
                }
            }
        }
        return ApplyResult(created, updated)
    }

    /** 同一事实出现在多个维度时只留置信度最高的那条（internal 供单测直接验证）。 */
    internal fun dropRedundantDimensions(items: Collection<SoulAnalyzer.RawInsight>): List<SoulAnalyzer.RawInsight> {
        val list = items.toList()
        val dropped = mutableSetOf<Int>()
        for (i in list.indices) {
            if (i in dropped) continue
            for (j in i + 1 until list.size) {
                if (j in dropped) continue
                if (TextBigrams.jaccard(list[i].description, list[j].description) < 0.62) continue
                if (list[j].confidence > list[i].confidence) {
                    dropped += i
                    break
                }
                dropped += j
            }
        }
        return list.filterIndexed { index, _ -> index !in dropped }
    }
}
