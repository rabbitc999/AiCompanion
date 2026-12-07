package com.rabbitc.aicompanion.core.memory

/**
 * 记忆 / 画像页的可信度筛选阈值。
 *
 * 注意和抽取门槛分开：抽取门槛（`MemoryExtractor.MIN_CONFIDENCE`，0.85）决定「这条记忆能不能被系统采用」，
 * 这里的 0.90 只是**列表筛选**的「高可信」分界，用户想先看最可靠的那批。
 */
object MemoryConfidence {

    /** ≥90% 算高可信；低于它算低可信。 */
    const val THRESHOLD = 0.90
}
