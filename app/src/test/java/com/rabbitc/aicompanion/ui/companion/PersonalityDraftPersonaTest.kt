package com.rabbitc.aicompanion.ui.companion

import com.rabbitc.aicompanion.core.companion.PersonaSettings
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 角色编辑页草稿与 [PersonaSettings] 的契约测试。
 *
 * 编辑页每次自动保存都用 [PersonalityDraft] 重建整份 personalityJson，
 * 所以这六个键必须既能在重建后留下来，也能在老角色缺键时回落默认。
 */
class PersonalityDraftPersonaTest {

    /**
     * 默认草稿的字段缺省值必须与 PersonaSettings 的契约一致：类型选陪伴、情绪与关系均开启。
     *
     * 这里显式用 `encodeDefaults = true`：kotlinx.serialization 默认会省略等于默认值的字段，
     * 那样序列化结果里根本没有 personaKind 键，测不到草稿自身的缺省契约；
     * 运行时省略该键由 PersonaSettings.kindOf() / CLI fill_defaults() 回落陪伴，属另一条兼容路径。
     */
    @Test
    fun `default draft matches persona settings defaults`() {
        val explicitJson = Json { encodeDefaults = true }
        val payload = explicitJson.encodeToString(PersonalityDraft.serializer(), PersonalityDraft())
        assertEquals(PersonaSettings.KIND_COMPANION, PersonaSettings.selectedKindOf(payload))
        assertEquals(PersonaSettings.KIND_COMPANION, PersonaSettings.kindOf(payload))
        assertTrue(PersonaSettings.moodEnabledOf(payload))
        assertTrue(PersonaSettings.relationEnabledOf(payload))
        assertEquals("", PersonaSettings.advisorSceneOf(payload))
        assertEquals("", PersonaSettings.advisorToneOf(payload))
        assertEquals("", PersonaSettings.advisorProfileOf(payload))
        assertTrue(PersonaSettings.companionModeOf(payload))
        assertFalse(PersonaSettings.relationLockedOf(payload))
    }

    /** 军师草稿经 RelationCodec 包装后，六个键仍可被 PersonaSettings 原样读出。 */
    @Test
    fun `advisor draft preserves persona keys through relation codec`() {
        val draft = PersonalityDraft(
            personaKind = PersonaSettings.KIND_ADVISOR,
            moodEnabled = false,
            relationEnabled = false,
            advisorScene = "回 HR",
            advisorTone = "有边界感",
            advisorProfile = "五年后端经验，正在谈薪",
            companionMode = false,
            relationLocked = true,
        )
        val payload = Json.encodeToString(PersonalityDraft.serializer(), draft)
        val stored = RelationCodec.write(payload, RelationProfile(kind = RelationKind.LOVER))
        assertTrue(PersonaSettings.isAdvisor(stored))
        assertFalse(PersonaSettings.moodEnabledOf(stored))
        assertFalse(PersonaSettings.relationEnabledOf(stored))
        assertEquals("回 HR", PersonaSettings.advisorSceneOf(stored))
        assertEquals("有边界感", PersonaSettings.advisorToneOf(stored))
        assertEquals("五年后端经验，正在谈薪", PersonaSettings.advisorProfileOf(stored))
        assertFalse(PersonaSettings.companionModeOf(stored))
        assertTrue(PersonaSettings.relationLockedOf(stored))
        assertFalse("军师不生效陪伴模式", PersonaSettings.companionModeAppliesOf(stored))
        assertFalse("军师不生效关系锁定", PersonaSettings.relationLockAppliesOf(stored))
        assertEquals(RelationKind.LOVER, RelationCodec.read(stored).kind)
    }

    /** 老角色缺这些键时，反序列化与读取器都不能失败，并按陪伴 + 双开回落。 */
    @Test
    fun `legacy personality decodes with default persona settings`() {
        val legacy = """{"styles":["温柔"],"mbti":"INTJ","summaryThinking":false}"""
        val decoded = Json.decodeFromString(PersonalityDraft.serializer(), legacy)
        assertEquals("老角色类型为空时自动选陪伴", PersonaSettings.KIND_COMPANION, decoded.personaKind)
        assertEquals(PersonaSettings.KIND_COMPANION, PersonaSettings.kindOf(legacy))
        assertTrue(decoded.moodEnabled)
        assertTrue(decoded.relationEnabled)
        assertTrue(decoded.companionMode)
        assertFalse(decoded.relationLocked)
        assertEquals("", decoded.advisorProfile)
    }
}
