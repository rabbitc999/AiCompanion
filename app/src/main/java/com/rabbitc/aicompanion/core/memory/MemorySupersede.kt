package com.rabbitc.aicompanion.core.memory

import com.rabbitc.aicompanion.core.common.TextBigrams
import com.rabbitc.aicompanion.core.data.db.MemoryEntity

/**
 * 记忆的「取代」判定：新事实覆盖旧事实时，旧条目要标记为失效，不再进 prompt。
 *
 * 为什么不能只靠文本相似度：Jaccard 只看字面，「她叫我妹妹」和「她改叫糖果，别再叫妹妹」
 * 的二元组几乎不重合，但后者明确推翻了前者。所以这里靠**改口信号词 + 主题关键词重合**判断。
 *
 * 只做「同一主题上的改口」判定，宁可漏判也不误判——误判会丢掉本来正确的记忆。
 */
object MemorySupersede {

    /** 主题二元组的最小重合数，防止「叫小」这类片段造成误判。 */
    const val MIN_TOPIC_OVERLAP = 2

    /**
     * 明确表达「改口 / 更正 / 不再」的信号。出现这些词，才考虑取代既有记忆。
     */
    private val REVISION_MARKERS = listOf(
        "改叫", "改口", "不再叫", "别再叫", "不要叫", "不要再叫", "改成", "改为",
        "更正", "更正为", "纠正", "其实不是", "刚才说错", "之前说错", "说错了",
        "搞错了", "记错了", "说成", "已经不是", "现在是", "现在叫", "后来改",
        "换成了", "取消了", "作废",
    )

    /**
     * 新记忆是否取代了某条旧记忆。
     *
     * @param newContent 新抽取到的记忆正文
     * @param old 候选旧记忆（未失效的）
     * @return 旧记忆 id（>0 表示取代）；不取代返回 0
     */
    fun resolve(newContent: String, old: List<MemoryEntity>): Long {
        if (newContent.isBlank() || old.isEmpty()) return 0
        val revised = REVISION_MARKERS.any { it in newContent }
        if (!revised) return 0
        // 改口句里往往同时带着新旧两个说法，取和新内容主题重合度最高的那条旧记忆
        val newTopic = topicOf(newContent)
        if (newTopic.isEmpty()) return 0
        // 至少两个主题二元组重合才算同一件事：单个「叫小」这类通用片段太容易误判
        val best = old.filter { m -> m.id > 0L && m.supersededBy == 0L }
            .map { m -> m to topicOf(m.content).count { it in newTopic } }
            .filter { it.second >= MIN_TOPIC_OVERLAP }
            .maxByOrNull { it.second }
        return best?.first?.id ?: 0
    }

    /**
     * 抽出主题词：用通用字符二元组，不再硬编码「妹妹 / 糖果 / 应人石」这些具体实体。
     *
     * 硬编码词表只认得某一段聊天里的名词，换个称呼、换个地点就全部漏判；
     * 二元组能覆盖任意新实体，虚词字符已在 [TextBigrams] 里剔掉，不会让「她的 / 我的」凑出假重合。
     * 仍要求先出现改口信号才调用，所以宁可漏判也不会把普通新记忆当成更正。
     */
    private fun topicOf(text: String): Set<String> = TextBigrams.of(text)

    /**
     * 两条记忆是否语义冲突（主题相同且新条目带改口信号）。给去重逻辑补充 Jaccard 的盲区。
     */
    fun conflicts(newContent: String, oldContent: String): Boolean {
        if (newContent.isBlank() || oldContent.isBlank()) return false
        if (!REVISION_MARKERS.any { it in newContent }) return false
        val a = topicOf(newContent)
        val b = topicOf(oldContent)
        return a.count { it in b } >= MIN_TOPIC_OVERLAP
    }
}
