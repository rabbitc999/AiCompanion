package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「减少关心频率」：清楚统计关心次数，只进动态区（不稳定区），开关默认开。 */
class CareFrequencyTest {

    private fun msg(id: Long, role: String, content: String) =
        MessageEntity(id = id, conversationId = 1, role = role, content = content)

    private fun companion() = CompanionEntity(
        id = 1,
        name = "小雪",
        personalityJson = RelationCodec.write(
            "{}",
            RelationProfile(RelationKind.BESTIE, 50),
        ),
    )

    @Test
    fun `counts assistant care messages and recent categories`() {
        val history = listOf(
            msg(1, "user", "好累啊"),
            msg(2, "assistant", "今天辛苦了，早点睡吧。"),
            msg(3, "user", "嗯"),
            msg(4, "assistant", "记得多喝水。"),
            msg(5, "assistant", "路上小心，到家说一声。"),
            msg(6, "assistant", "这个方案我觉得可以。"),
            msg(7, "assistant", "别熬夜了，早点休息。"),
        )
        val s = CareFrequency.stats(history)
        assertEquals(4, s.count)
        assertEquals(listOf("喝水吃饭", "出行安全", "睡觉休息"), s.recent)
    }

    @Test
    fun `user messages and plain replies are not counted`() {
        val history = listOf(
            msg(1, "user", "早点睡"),
            msg(2, "assistant", "好的。"),
        )
        assertEquals(0, CareFrequency.stats(history).count)
    }

    @Test
    fun `note carries count and enough branch, and is empty when disabled`() {
        val history = listOf(
            msg(1, "user", "在吗"),
            msg(2, "assistant", "早点睡。"),
            msg(3, "user", "嗯"),
            msg(4, "assistant", "多喝水。"),
            msg(5, "user", "好"),
            msg(6, "assistant", "路上小心。"),
        )
        val on = CareFrequency.note(history, true)
        assertTrue(on.contains("3 次"))
        assertTrue(on.contains("已经够多了"))
        assertEquals("", CareFrequency.note(history, false))

        val low = CareFrequency.note(history.take(2), true)
        assertTrue(low.contains("1 次"))
        assertFalse(low.contains("已经够多了"))
    }

    @Test
    fun `care block stays in dynamic context, never in stable system`() {
        val history = listOf(
            msg(1, "user", "在吗"),
            msg(2, "assistant", "早点睡吧。"),
            msg(3, "user", "好"),
            msg(4, "assistant", "记得多喝水。"),
            msg(5, "user", "睡不着"),
        )
        val companion = companion()
        val on = DshContext.assemble(
            companion = companion,
            relationLocked = false,
            history = history,
            current = null,
            reduceCareFrequency = true,
        )
        assertFalse("关心次数不能进稳定 system（会打穿缓存前缀）", on.system.contains("关心次数"))
        assertTrue(on.dynamicContext.contains("关心次数"))
        assertTrue(on.dynamicContext.contains("2 次"))

        val off = DshContext.assemble(
            companion = companion,
            relationLocked = false,
            history = history,
            current = null,
            reduceCareFrequency = false,
        )
        assertFalse(off.system.contains("关心次数"))
        assertFalse(off.dynamicContext.contains("关心次数"))
        // 关闭开关后稳定区不受影响
        assertEquals(on.system, off.system)
    }
}
