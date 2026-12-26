package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.companion.PersonaSettings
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
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 陪伴模式与角色级「不让 Ta 修改关系」的上下文装配验证。
 *
 * 硬口径：
 * 1. 陪伴模式默认开，开启后既不注入经过时长，也禁止责怪久未回复；
 * 2. 两项都只存在 `personalityJson`，仅陪伴类型生效，军师一律不生效；
 * 3. 聊天全局设置不再读写关系锁定，锁与不锁由角色档案逐角色决定。
 */
class CompanionModePromptTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = ZonedDateTime.of(2026, 12, 26, 18, 0, 0, 0, zone).toInstant().toEpochMilli()

    /** 构造角色并把关系档案写进同一份 personalityJson。 */
    private fun companion(personaJson: String): CompanionEntity = CompanionEntity(
        id = 1,
        name = "小雪",
        personalityJson = RelationCodec.write(
            personaJson,
            RelationProfile(RelationKind.LOVER, "FEMALE", "MALE"),
        ),
    )

    /** 组装 30 天前有过一轮对话后、今天重新发消息的计划。 */
    private fun plan(
        personaJson: String,
        relationLocked: Boolean = false,
        companionMode: Boolean = PersonaSettings.companionModeAppliesOf(personaJson),
    ): DshContext.Plan {
        val history = listOf(
            MessageEntity(id = 1, conversationId = 1, role = "user", content = "昨天见", createdAt = now - 30L * 86_400_000 - 60_000),
            MessageEntity(id = 2, conversationId = 1, role = "assistant", content = "好呀", createdAt = now - 30L * 86_400_000),
        )
        val current = MessageEntity(id = 3, conversationId = 1, role = "user", content = "在吗", createdAt = now)
        return DshContext.assemble(
            companion = companion(personaJson),
            relationLocked = relationLocked,
            history = history,
            current = current,
            companionMode = companionMode,
            now = now,
            zoneId = zone,
        )
    }

    /** 陪伴模式开启时，30 天间隔既不给时长，也必须写明不许责怪。 */
    @Test
    fun `陪伴模式隐藏 30 天间隔并禁止责怪久未回复`() {
        val p = plan("""{"companionMode":true}""")
        assertFalse("不能把 30 天间隔喂给模型", p.timeContext.contains("距上一条消息"))
        assertFalse(p.timeContext.contains("30 天"))
        assertTrue(p.dynamicContext.contains("【陪伴模式】"))
        assertTrue(p.dynamicContext.contains("不要提起隔了多久"))
        assertTrue(p.dynamicContext.contains("不要表达委屈、埋怨"))
    }

    /** 关掉陪伴模式后恢复原有经过时长，且不再注入陪伴模式规则。 */
    @Test
    fun `关闭陪伴模式恢复经过时长`() {
        val p = plan("""{"companionMode":false}""")
        assertTrue(p.timeContext.contains("距上一条消息：30 天"))
        assertFalse(p.dynamicContext.contains("【陪伴模式】"))
    }

    /** 军师角色即使 JSON 里写了 companionMode=true / relationLocked=true 也不生效。 */
    @Test
    fun `陪伴模式与关系锁定仅对陪伴类型生效`() {
        val advisor = """{"personaKind":"ADVISOR","companionMode":true,"relationLocked":true,"moodEnabled":false,"relationEnabled":false}"""
        val p = plan(advisor, companionMode = true)
        assertFalse("军师不注入陪伴模式规则", p.dynamicContext.contains("【陪伴模式】"))
        assertTrue("陪伴模式门控不生效时时间块仍带经过时长", p.timeContext.contains("距上一条消息：30 天"))
        assertFalse("军师不注入关系指令", p.dynamicContext.contains("relation 一律填 null"))
        assertFalse(PersonaSettings.companionModeAppliesOf(advisor))
        assertFalse(PersonaSettings.relationLockAppliesOf(advisor))
    }

    /** 关系锁定由角色自己决定：锁定后动态区禁止改关系，未锁时仍给可改说明。 */
    @Test
    fun `不让 Ta 修改关系按角色生效`() {
        val locked = plan("""{"relationLocked":true}""")
        assertTrue(locked.dynamicContext.contains("relation 一律填 null"))
        assertFalse(locked.dynamicContext.contains("\"kind\""))

        val unlocked = plan("""{"relationLocked":false}""")
        assertFalse(unlocked.dynamicContext.contains("relation 一律填 null"))
        assertTrue(unlocked.dynamicContext.contains("\"kind\""))

        // 旧聊天全局传入的 relationLocked 仍作为兜底，保证旧调用点不退化
        val legacyCaller = plan("{}", relationLocked = true)
        assertTrue(legacyCaller.dynamicContext.contains("relation 一律填 null"))
    }

    /** 旧角色缺键时陪伴模式默认开，不会因升级突然开始数天数。 */
    @Test
    fun `老角色缺键时陪伴模式默认开启`() {
        val p = plan("{}", companionMode = PersonaSettings.companionModeAppliesOf("{}"))
        assertFalse(p.timeContext.contains("距上一条消息"))
        assertTrue(p.dynamicContext.contains("【陪伴模式】"))
        assertEquals("user", p.messages.last().role)
        assertEquals("在吗", p.messages.last().content)
    }
}
