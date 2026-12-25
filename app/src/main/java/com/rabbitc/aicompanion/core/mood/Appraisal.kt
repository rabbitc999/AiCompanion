package com.rabbitc.aicompanion.core.mood

import com.rabbitc.aicompanion.core.intent.IntentAppraisal

/**
 * 评价层薄包装：兼容旧调用，实际判定统一走 [IntentAppraisal]。
 *
 * 原先这里与 `RelationEscalation` 各维护一份关键词表，导致「我和前女友分手了」被误判、
 * 光秃秃的「对不起」被当成强安抚。现在只保留 `isSoothing` / `isHurtful` 两个查询入口，
 * 具体指向性、优先级与强度均由意图评价层决定。
 */
object Appraisal {

    /** 是否为有效安抚：有内容的道歉，或带道歉词的主动靠近。 */
    fun isSoothing(text: String): Boolean {
        val v = IntentAppraisal.evaluate(text)
        return v.intent == IntentAppraisal.Intent.REPAIR ||
            (v.intent == IntentAppraisal.Intent.APPROACH && v.category == IntentAppraisal.Category.APOLOGY)
    }

    /** 是否为明确伤害：伤害词优先于道歉词，第三人称辱骂同样计入。 */
    fun isHurtful(text: String): Boolean =
        IntentAppraisal.evaluate(text).intent == IntentAppraisal.Intent.HURTFUL
}
