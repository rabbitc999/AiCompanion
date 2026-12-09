package com.rabbitc.aicompanion.core.relation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「改关系类型不能动好感度」。
 *
 * 现场问题：用户点一下关系类型，好感度就变成了预设值。
 *
 * 根因是**推导值被当成真值写了回去**：老角色（personalityJson 里还没有关系档案）载入时，
 * `profile` 是按 `legacyStageFrom(stage)` 推出来的（好感度 85/70/45/30 这些默认值），
 * 用户一点类型，整个推导出来的 profile 就被落库了。
 *
 * 这里钉死的是语义：`copy(kind = ...)` 必须只改类型，其余字段一个都不许动。
 */
class RelationKindChangeTest {

    @Test
    fun `changing kind preserves affinity`() {
        val before = RelationProfile(RelationKind.STRANGER, 37, "我的设定", "MALE", "FEMALE")
        val after = before.copy(kind = RelationKind.BESTIE)
        assertEquals("好感度不该变", 37, after.affinity)
        assertEquals("扮演资料不该变", "我的设定", after.roleplay)
        assertEquals("角色性别不该变", "MALE", after.companionGender)
        assertEquals("用户性别不该变", "FEMALE", after.userGender)
        assertEquals("类型该变", RelationKind.BESTIE, after.kind)
    }

    @Test
    fun `changing kind does not affect any field through serialization`() {
        // 走一遍真实的读写链路：write -> read，好感度必须原样回来
        val before = RelationProfile(RelationKind.FRIEND, 41, "设定", "FEMALE", "MALE")
        val jsonBefore = RelationCodec.write("""{"styles":["温柔"]}""", before)

        // 用户点了「闺蜜」
        val changed = RelationCodec.read(jsonBefore).copy(kind = RelationKind.BESTIE)
        val jsonAfter = RelationCodec.write(jsonBefore, changed)
        val back = RelationCodec.read(jsonAfter)

        assertEquals(41, back.affinity)
        assertEquals(RelationKind.BESTIE, back.kind)
        assertEquals("MALE", back.userGender)
        assertTrue("别人的字段不能丢", jsonAfter.contains("温柔"))
    }

    @Test
    fun `legacy derivation is distinguishable from a stored profile`() {
        // 老角色载入时用的是推导值——这正是 bug 的来源
        val derived = RelationCodec.legacyStageFrom("稳定")
        assertEquals("推导出来的好感度是预设的 85", 85, derived.affinity)

        // 而真实档案读出来应该是用户实际持有的值
        val real = RelationCodec.read(
            RelationCodec.write("{}", RelationProfile(RelationKind.FRIEND, 23)),
        )
        assertEquals("真实档案不该被改成预设值", 23, real.affinity)

        // 判定依据：personalityJson 里有没有 relationKind 这个键
        val hasProfile = """{"relationKind":"FRIEND","affinity":23}"""
            .contains("\"${RelationProfile.KEY_KIND}\"")
        assertTrue(hasProfile)
        val noProfile = """{"styles":["温柔"]}"""
        assertTrue(
            "没有关系档案的老数据要被识别出来",
            !noProfile.contains("\"${RelationProfile.KEY_KIND}\""),
        )
    }

    @Test
    fun `stage follows affinity not kind`() {
        // relationshipStage 是旧字段，它跟好感度走——不能因为改成情侣就跳到「稳定」
        val lowAsLover = RelationProfile(RelationKind.LOVER, 10)
        assertEquals("好感度 10 不该算稳定", AffinityTier.STRANGER, lowAsLover.tier)

        val highAsFriend = RelationProfile(RelationKind.FRIEND, 95)
        assertEquals("朋友也能到满档", AffinityTier.DEVOTED, highAsFriend.tier)
        // 但满档称呼按类型走：情侣叫挚爱，其他亲近关系叫至交
        assertEquals("至交", highAsFriend.displayTierLabel)
        assertEquals("挚爱", RelationProfile(RelationKind.LOVER, 95).displayTierLabel)
        assertEquals("至交", RelationProfile(RelationKind.BESTIE, 95).displayTierLabel)
        assertEquals("至交", RelationProfile(RelationKind.BRO, 95).displayTierLabel)
    }
}
