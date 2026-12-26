package com.rabbitc.aicompanion.core.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 角色定位与角色级能力开关：老角色兼容、严格布尔与军师参数解析。 */
class PersonaSettingsTest {

    @Test
    fun `老角色缺省陪伴且情绪与关系均开启`() {
        assertEquals(PersonaSettings.KIND_COMPANION, PersonaSettings.kindOf("{}"))
        assertFalse(PersonaSettings.isAdvisor("{}"))
        assertTrue(PersonaSettings.moodEnabledOf("{}"))
        assertTrue(PersonaSettings.relationEnabledOf("{}"))
        assertEquals("", PersonaSettings.advisorSceneOf("{}"))
        assertEquals("", PersonaSettings.advisorToneOf("{}"))
        assertEquals("", PersonaSettings.advisorProfileOf("{}"))
    }

    @Test
    fun `布尔开关只认字面量且坏 JSON 回落默认`() {
        assertTrue(PersonaSettings.moodEnabledOf("""{"moodEnabled":false}""") == false)
        assertFalse(PersonaSettings.relationEnabledOf("""{"relationEnabled":false}"""))
        // 字符串 "false" 与数字 0 一律不当 false，避免脏数据把情绪或关系误关
        assertTrue(PersonaSettings.moodEnabledOf("""{"moodEnabled":"false"}"""))
        assertTrue(PersonaSettings.relationEnabledOf("""{"relationEnabled":0}"""))
        assertTrue(PersonaSettings.moodEnabledOf("坏 JSON"))
        assertTrue(PersonaSettings.relationEnabledOf("[]"))
    }

    @Test
    fun `已选角色定位与行为回落分离且选完即锁定`() {
        assertEquals(null, PersonaSettings.selectedKindOf("{}"))
        assertEquals(null, PersonaSettings.selectedKindOf("""{"personaKind":""}"""))
        assertEquals(null, PersonaSettings.selectedKindOf("""{"personaKind":"ASSISTANT"}"""))
        assertEquals(PersonaSettings.KIND_COMPANION, PersonaSettings.selectedKindOf("""{"personaKind":"COMPANION"}"""))
        assertEquals(PersonaSettings.KIND_ADVISOR, PersonaSettings.selectedKindOf("""{"personaKind":"ADVISOR"}"""))
        assertEquals(PersonaSettings.KIND_COMPANION, PersonaSettings.kindOf("""{"personaKind":""}"""))
    }

    @Test
    fun `未知定位回落陪伴且军师参数按字符串读取`() {
        assertEquals(PersonaSettings.KIND_COMPANION, PersonaSettings.kindOf("""{"personaKind":"ASSISTANT"}"""))
        assertTrue(PersonaSettings.isAdvisor("""{"personaKind":"ADVISOR"}"""))
        val raw = """
            {
              "personaKind": "ADVISOR",
              "moodEnabled": false,
              "relationEnabled": false,
              "advisorScene": "回 HR",
              "advisorTone": "稳妥",
              "advisorProfile": "简历要点：三年 Android"
            }
        """.trimIndent()
        assertTrue(PersonaSettings.isAdvisor(raw))
        assertFalse(PersonaSettings.moodEnabledOf(raw))
        assertFalse(PersonaSettings.relationEnabledOf(raw))
        assertEquals("回 HR", PersonaSettings.advisorSceneOf(raw))
        assertEquals("稳妥", PersonaSettings.advisorToneOf(raw))
        assertEquals("简历要点：三年 Android", PersonaSettings.advisorProfileOf(raw))
    }

    @Test
    fun `陪伴模式默认开且关系锁定默认关`() {
        assertTrue(PersonaSettings.companionModeOf("{}"))
        assertTrue(PersonaSettings.companionModeAppliesOf("{}"))
        assertFalse(PersonaSettings.relationLockedOf("{}"))
        assertFalse(PersonaSettings.relationLockAppliesOf("{}"))
        assertFalse(PersonaSettings.companionModeOf("""{"companionMode":false}"""))
        assertFalse(PersonaSettings.companionModeAppliesOf("""{"companionMode":false}"""))
        assertTrue(PersonaSettings.relationLockedOf("""{"relationLocked":true}"""))
        assertTrue(PersonaSettings.relationLockAppliesOf("""{"relationLocked":true}"""))
    }

    @Test
    fun `陪伴模式与关系锁定只认布尔字面量`() {
        for (dirty in listOf("\"false\"", "\"true\"", "0", "1", "null", "{}")) {
            assertTrue("脏值 $dirty 不应关掉陪伴模式", PersonaSettings.companionModeOf("""{"companionMode":$dirty}"""))
            assertFalse("脏值 $dirty 不应打开关系锁定", PersonaSettings.relationLockedOf("""{"relationLocked":$dirty}"""))
        }
    }

    @Test
    fun `陪伴模式与关系锁定仅对陪伴类型生效`() {
        val advisor = """{"personaKind":"ADVISOR","companionMode":true,"relationLocked":true}"""
        assertTrue(PersonaSettings.companionModeOf(advisor))
        assertTrue(PersonaSettings.relationLockedOf(advisor))
        assertFalse(PersonaSettings.companionModeAppliesOf(advisor))
        assertFalse(PersonaSettings.relationLockAppliesOf(advisor))
    }
}
