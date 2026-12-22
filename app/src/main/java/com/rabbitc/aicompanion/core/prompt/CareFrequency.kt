package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates

/**
 * 「减少关心频率」：统计本段对话里助手已经关心 / 叮嘱过对方多少次，并把次数放进动态上下文。
 *
 * 只进动态区（不稳定区），每轮随对话变化，绝不进稳定 system（否则会打穿缓存前缀）。
 * 开关默认开启，可在聊天设置里关闭；关闭时不注入该块，提示词与旧版一致。
 * 统计口径是启发式的：只看最近 [WINDOW_MESSAGES] 条里的助手消息，一条命中任一关心类别算一次；
 * 与 CLI 的 `cli/src/care.rs` 保持同一份类别表和窗口，两边不要单独改。
 */
object CareFrequency {
    const val KEY_ENABLED = "reduce_care_frequency"
    const val DEFAULT_ENABLED = true

    /** 达到这个次数后提示词直接告诉模型「已经够多了」。 */
    const val ENOUGH_COUNT = 3

    /** 统计窗口与 CLI 一致（最近 160 条消息，与上下文拉取上限对齐）。 */
    const val WINDOW_MESSAGES = 160

    /** 「最近提过」最多保留几个类别。 */
    const val MAX_RECENT = 3

    /** 关心类别 → 触发词；类别名直接写进提示词，触发词不要收太宽的词（如裸「记得」）。 */
    private val CATEGORIES: List<Pair<String, List<String>>> = listOf(
        "睡觉休息" to listOf(
            "早点睡", "早点休息", "早睡", "别熬夜", "少熬夜", "别太晚睡", "别熬太晚",
            "好好休息", "多休息", "注意休息", "别太累", "别累着", "休息好", "睡个好觉",
        ),
        "喝水吃饭" to listOf(
            "多喝水", "多喝热水", "记得喝水", "按时吃饭", "好好吃饭", "记得吃饭",
            "别饿着", "别空腹", "多吃点", "少吃点", "少喝点", "少喝酒", "少抽烟", "少抽点", "别抽烟",
        ),
        "天气穿衣" to listOf(
            "记得带伞", "带把伞", "带伞", "记得加衣", "多穿点", "多穿", "注意保暖",
            "别着凉", "别感冒", "防暑", "防晒", "降温了",
        ),
        "身体吃药" to listOf(
            "按时吃药", "记得吃药", "吃药", "注意身体", "保重身体", "照顾好自己",
            "照顾自己", "别硬撑", "多注意身体", "注意饮食",
        ),
        "出行安全" to listOf(
            "注意安全", "路上小心", "小心点", "慢点走", "慢点开", "开车小心",
            "早点回家", "注意看路", "注意车",
        ),
        "反复叮嘱" to listOf(
            "记得早点", "记得要", "记得别", "记得多", "记得吃", "记得喝", "记得睡",
            "记得休息", "记得穿", "记得带", "记得安全", "记得吃药", "记得回", "记得给",
            "记得关", "记得锁", "别忘", "别忘了", "提醒你", "提醒一下", "叮嘱你",
        ),
    )

    data class Stats(val count: Int, val recent: List<String>)

    /**
     * 从历史消息里统计关心次数与最近提过的类别（只看最近 [WINDOW_MESSAGES] 条里的助手消息）。
     * @param history 时间正序的历史消息（含 user / assistant 等）
     */
    fun stats(history: List<MessageEntity>): Stats {
        var count = 0
        // 记录每个类别最近一次出现的序号；LinkedHashMap 按最近出现顺序重排。
        val lastSeen = LinkedHashMap<String, Int>()
        history.takeLast(WINDOW_MESSAGES).forEachIndexed { index, msg ->
            if (msg.role != "assistant") return@forEachIndexed
            val category = categoryOf(msg.content) ?: return@forEachIndexed
            count++
            lastSeen.remove(category)
            lastSeen[category] = index
        }
        val recent = lastSeen.entries.sortedBy { it.value }.map { it.key }.takeLast(MAX_RECENT)
        return Stats(count, recent)
    }

    /** 一条助手消息命中的第一个关心类别；没命中返回 null。 */
    fun categoryOf(text: String): String? {
        if (text.isBlank()) return null
        return CATEGORIES.firstOrNull { (_, words) -> words.any { text.contains(it) } }?.first
    }

    /**
     * 渲染动态区的「关心次数」块（带前后换行）；开关关闭返回空串，不占提示词。
     * @param history 时间正序的历史消息
     * @param enabled 设置项 `reduce_care_frequency`
     */
    fun note(history: List<MessageEntity>, enabled: Boolean): String {
        if (!enabled) return ""
        val s = stats(history)
        val rendered = PromptTemplates.render(
            "care_note",
            mapOf(
                "count" to s.count,
                "recent" to s.recent.joinToString("、"),
                "over" to (s.count >= ENOUGH_COUNT),
            ),
        ).trim()
        return if (rendered.isEmpty()) "" else "\n$rendered\n"
    }
}
