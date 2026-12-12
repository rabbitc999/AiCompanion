package com.rabbitc.aicompanion.core.mood

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.relation.RelationKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodPromptTest {

    private val companion = CompanionEntity(id = 1, name = "小满")

    @Test
    fun `情绪只进动态区绝不进稳定 system`() {
        val stable = com.rabbitc.aicompanion.core.prompt.PromptAssembler
            .buildStableSystemPrompt(companion)
        val volatile = com.rabbitc.aicompanion.core.prompt.PromptAssembler
            .buildVolatileContext(companion, emptyList(), emptyList(), moodEnabled = true)

        // 稳定区只教 JSON 字段格式，不注入「你此刻的情绪」和评分规则
        assertFalse(stable.contains("你此刻的情绪"))
        assertFalse(stable.contains("评价规则"))
        assertFalse(stable.contains("why 写评价"))
        assertTrue(stable.contains("\"mood\""))
        assertTrue(volatile.contains("mood"))
        assertTrue(volatile.contains("评价规则"))
    }

    @Test
    fun `关掉情绪后动态区完全不出现`() {
        val volatile = com.rabbitc.aicompanion.core.prompt.PromptAssembler.buildVolatileContext(
            companion, emptyList(), emptyList(), moodEnabled = false,
        )
        assertFalse(volatile.contains("mood"))
        assertFalse(volatile.contains("评价规则"))
    }

    @Test
    fun `给用户看的是档位描述不是小数`() {
        val state = MoodState(
            at = 0, v = -0.6, a = 0.7, tension = 0.2,
            why = "我觉得她根本不在乎我", cause = "对方",
        )
        val text = state.describe()
        assertTrue(text.contains("不在乎"))
        assertFalse(text.contains("-0.6"))
        assertFalse(text.contains("0.7"))
    }

    @Test
    fun `情绪块只写状态与评价规则不再重复关系分寸`() {
        val profile = MoodProfile.from("{}")
        val lover = MoodPrompt.volatilePart(null, profile, true, RelationKind.LOVER)
        val stranger = MoodPrompt.volatilePart(null, profile, true, RelationKind.STRANGER)
        // 分寸已合并到统一的状态块，由好感度/关系类型负责，情绪块不再各写一遍
        assertFalse("情绪块不该再说够亲近", lover.contains("你们够亲近"))
        assertFalse("情绪块不该再说还不熟", stranger.contains("你们还不熟"))
        assertTrue("情绪块只留状态", lover.contains("此刻心情"))
    }

    @Test
    fun `没有今天的状态也注入心情档位平`() {
        val text = MoodPrompt.volatilePart(null, MoodProfile.from("{}"), true, RelationKind.FRIEND)
        assertTrue("无状态也要给档位，别让 AI 不知道此刻心情", text.contains("此刻心情：平静"))
        assertTrue(text.contains("此刻心情"))
    }

    @Test
    fun `有状态按档位给出好坏差`() {
        val good = MoodState(at = 0, v = 0.8, a = 0.5, tension = 0.1, why = "", cause = "")
        val bad = MoodState(at = 0, v = -0.7, a = 0.6, tension = 0.2, why = "", cause = "")
        assertTrue(MoodPrompt.volatilePart(good, MoodProfile.from("{}"), true, RelationKind.FRIEND)
            .contains("此刻心情：好"))
        assertTrue(MoodPrompt.volatilePart(bad, MoodProfile.from("{}"), true, RelationKind.FRIEND)
            .contains("此刻心情：差"))
    }

    @Test
    fun `SEC 四问和 why 写评价都写进提示词`() {
        val text = MoodPrompt.volatilePart(null, MoodProfile.from("{}"), true, RelationKind.FRIEND)
        assertTrue(text.contains("相关吗"))
        assertTrue(text.contains("责任归属"))
        assertTrue(text.contains("写评价不写事件"))
    }

    @Test
    fun `angry mood may choose silence`() {
        val text = MoodPrompt.volatilePart(null, MoodProfile.from("{}"), true, RelationKind.FRIEND)
        assertTrue("生气时可以直接沉默不回复", text.contains("有权不回应"))
        assertTrue(text.contains("直接沉默"))
    }
}
