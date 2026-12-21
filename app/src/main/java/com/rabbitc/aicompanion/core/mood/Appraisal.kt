package com.rabbitc.aicompanion.core.mood

/**
 * 评价层：判断用户这句话在关系里「意味着什么」。
 *
 * 哄不哄不是关键词计数，但也不能为这点事再花一次 API：这里复用情绪那套评价口径，
 * 只识别明确的道歉 / 安抚和明确的伤害，模糊输入一律按中性处理。
 */
object Appraisal {

    enum class Move { SOOTHING, HURTFUL, NEUTRAL }

    private val SOOTHING = listOf(
        Regex("对不起|抱歉|我错了|原谅我|别生气|别不理我|不要不理我|我哄你|我来哄你"),
        Regex("我担心你|我很在意你|我还在乎你|你还好吗|怎么了|还生气吗|我们和好吧"),
    )
    private val HURTFUL = listOf(
        Regex("傻[逼叉]|蠢货|烦死|滚开|闭嘴|讨厌你|不要你了|分手|删了你|不在乎你|随你便"),
        Regex("你根本|你就是个|谁理你|别烦我|关你什么事"),
    )

    /**
     * 评估并给出结论。
     * @param text 文本
     */
    fun evaluate(text: String): Move = when {
        SOOTHING.any { it.containsMatchIn(text) } -> Move.SOOTHING
        HURTFUL.any { it.containsMatchIn(text) } -> Move.HURTFUL
        else -> Move.NEUTRAL
    }

    /**
     * 是否为安抚类话语。
     * @param text 文本
     */
    fun isSoothing(text: String): Boolean = evaluate(text) == Move.SOOTHING
    /**
     * 是否为伤害类话语。
     * @param text 文本
     */
    fun isHurtful(text: String): Boolean = evaluate(text) == Move.HURTFUL
}
