package com.rabbitc.aicompanion.ui.group

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.group.GroupPromptAssembler
import com.rabbitc.aicompanion.core.prompt.PromptAssembler

/** 群相关的 UI 小工具：默认群名、立位卡兜底、邀请列表里的一句话人设。 */
object GroupStanceEditor {

    /**
     * 默认群名：成员名用「、」连接；超过 12 字省略中间（AGENTS.md §11.10）。
     * 例：三段 → A、B、C；五段 → A、B、C、…、D、E 这种不进 UI，直接省略中间只留前后各两段。
     */
    fun defaultGroupName(names: List<String>): String {
        val clean = names.map { it.trim() }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) return ""
        val joined = clean.joinToString("、")
        if (joined.length <= 12) return joined
        if (clean.size <= 2) return joined.take(11) + "…"
        val head = clean.first()
        val tail = clean.last()
        return if (head.length + tail.length + 3 <= 12) "$head、…、$tail" else "$head、…".take(12)
    }

    /** 立位卡兜底：没填就按人格标签自动生成一句（立位卡不许缺）。 */
    fun stanceOrDefault(stance: String, personalityJson: String): String =
        GroupPromptAssembler.stanceOrDefault(stance, personalityJson)

    /** 邀请列表里的一句人设：前两个性格标签 + 群作用示例。 */
    fun groupRoleHint(companion: CompanionEntity): String {
        val p = PromptAssembler.parsePersonality(companion.personalityJson)
        val tags = (p.styles + p.emotions).take(2)
        return if (tags.isEmpty()) "暂无标签，进群后按立位卡说话" else tags.joinToString("、")
    }

    val ROLE_ORDER = listOf(GroupRole.HOST, GroupRole.MEMBER, GroupRole.LURKER, GroupRole.READONLY)
}
