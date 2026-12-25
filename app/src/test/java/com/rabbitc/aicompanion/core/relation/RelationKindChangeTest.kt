package com.rabbitc.aicompanion.core.relation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「改关系类型只改类型」。
 *
 * 用户在角色设置里点一下关系类型，只应该换称谓，**不能顺手改性别、自定义称谓或扮演资料**。
 * 这里钉死 `copy(kind = ...)` 与 `RelationCodec.write()` 的字段隔离。
 */
class RelationKindChangeTest {

    @Test
    fun `changing kind preserves genders and custom label`() {
        val before = RelationProfile(
            kind = RelationKind.STRANGER,
            companionGender = "MALE",
            userGender = "FEMALE",
            customLabel = "饭搭子",
        )
        val after = before.copy(kind = RelationKind.BESTIE)
        assertEquals("自定义称谓不该变", "饭搭子", after.customLabel)
        assertEquals("角色性别不该变", "MALE", after.companionGender)
        assertEquals("用户性别不该变", "FEMALE", after.userGender)
        assertEquals("类型该变", RelationKind.BESTIE, after.kind)
    }

    @Test
    fun `changing kind does not affect any field through serialization`() {
        val before = RelationProfile(
            kind = RelationKind.FRIEND,
            companionGender = "FEMALE",
            userGender = "MALE",
        )
        val jsonBefore = RelationCodec.write("""{"styles":["温柔"],"longDoc":"原始设定"}""", before)

        // 用户点了「闺蜜」
        val changed = RelationCodec.read(jsonBefore).copy(kind = RelationKind.BESTIE)
        val jsonAfter = RelationCodec.write(jsonBefore, changed)
        val back = RelationCodec.read(jsonAfter)

        assertEquals(RelationKind.BESTIE, back.kind)
        assertEquals("MALE", back.userGender)
        assertEquals("FEMALE", back.companionGender)
        assertTrue("别人的字段不能丢", jsonAfter.contains("温柔"))
        assertTrue("扮演资料不能丢", jsonAfter.contains("原始设定"))
    }

    @Test
    fun `legacy stage derivation is only a fallback`() {
        // 老角色载入时按旧阶段推一个称谓，但新库里的角色以 personalityJson 为准
        assertEquals(RelationKind.LOVER, RelationCodec.legacyStageFrom("稳定").kind)
        assertEquals(RelationKind.STRANGER, RelationCodec.legacyStageFrom("初识").kind)

        val real = RelationCodec.read(
            RelationCodec.write("{}", RelationProfile(RelationKind.FRIEND)),
        )
        assertEquals("真实档案不该被改成推导值", RelationKind.FRIEND, real.kind)

        val hasProfile = """{"relationKind":"FRIEND"}"""
            .contains("\"${RelationProfile.KEY_KIND}\"")
        assertTrue(hasProfile)
        val noProfile = """{"styles":["温柔"]}"""
        assertFalse(noProfile.contains("\"${RelationProfile.KEY_KIND}\""))
    }
}
