package com.rabbitc.aicompanion.ui.companion

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 性格矛盾检测与文字扮演长文本注入测试。 */
class PersonalityConflictsTest {

    @Test
    fun `conflicting dynamics are detected`() {
        val conflicts = CompanionsViewModel.personalityConflicts(
            styles = emptyList(),
            dynamics = listOf("主动型", "被动型"),
            emotions = emptyList(),
            expressions = emptyList(),
        )
        assertEquals(1, conflicts.size)
        assertTrue(conflicts[0].contains("主动型 × 被动型"))
    }

    @Test
    fun `conflicting styles and expressions are detected`() {
        val conflicts = CompanionsViewModel.personalityConflicts(
            styles = listOf("高冷", "黏人"),
            dynamics = emptyList(),
            emotions = emptyList(),
            expressions = listOf("短句", "长篇陪伴"),
        )
        assertEquals(2, conflicts.size)
    }

    @Test
    fun `no conflicts for harmonious personality`() {
        val conflicts = CompanionsViewModel.personalityConflicts(
            styles = listOf("温柔", "黏人"),
            dynamics = listOf("主动型"),
            emotions = listOf("细腻"),
            expressions = listOf("短句"),
        )
        assertTrue(conflicts.isEmpty())
    }

    @Test
    fun `slider conflicts are detected`() {
        val conflicts = CompanionsViewModel.personalityConflicts(
            styles = emptyList(),
            dynamics = emptyList(),
            emotions = emptyList(),
            expressions = emptyList(),
            sliders = mapOf("主动程度" to 80, "黏人程度" to 10),
        )
        assertTrue(conflicts.any { it.contains("主动程度") })
    }

    @Test
    fun `longDoc is injected into system prompt`() {
        val companion = CompanionEntity(
            name = "小雪",
            personalityJson = """{"longDoc":"她是海滨小城的图书管理员，说话总是慢慢的。"}""",
        )
        val prompt = PromptAssembler.buildSystemPrompt(companion, memories = emptyList(), insights = emptyList())
        assertTrue(prompt.contains("角色设定资料（文字扮演长文本"))
        assertTrue(prompt.contains("图书管理员"))
    }
}
