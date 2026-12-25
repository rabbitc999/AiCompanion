package com.rabbitc.aicompanion.core.relation

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提示词里必须同时带上：**性别、关系称谓**，并给出 relation 字段的用法。
 *
 * 删除好感度后，关系类型只决定分寸和边界，不再附带任何数值档位语气；
 * 这些断言防止关系档案从提示词里丢失，或旧的好感度口径回潮。
 */
class RelationPromptTest {

    private fun prompt(profile: RelationProfile): String {
        val json = RelationCodec.write("""{"styles":["温柔"]}""", profile)
        val companion = CompanionEntity(
            id = 1,
            name = "小雪",
            personalityJson = json,
        )
        return PromptAssembler.buildSystemPrompt(companion)
    }

    @Test
    fun `prompt carries gender and relation together`() {
        val text = prompt(
            RelationProfile(
                kind = RelationKind.BESTIE,
                companionGender = "FEMALE",
                userGender = "MALE",
            ),
        )
        assertTrue("缺性别", text.contains("你的性别") && text.contains("女"))
        assertTrue("缺对方性别", text.contains("对方的性别") && text.contains("男"))
        assertTrue("缺关系称谓", text.contains("闺蜜"))
        assertFalse("好感度已删除", text.contains("好感度"))
        assertTrue("缺关系档案标题", text.contains("【关系档案】"))
    }

    @Test
    fun `unspecified gender is stated as secret rather than omitted`() {
        val text = prompt(RelationProfile(RelationKind.FRIEND))
        assertTrue(text.contains("秘密"))
        assertTrue(text.contains("不要猜测"))
    }

    @Test
    fun `locked relation hides the directive instruction`() {
        val locked = PromptAssembler.buildSystemPrompt(
            CompanionEntity(
                id = 1,
                name = "小雪",
                personalityJson = RelationCodec.write("{}", RelationProfile(RelationKind.FRIEND)),
            ),
            relationLocked = true,
        )
        assertFalse("锁定时不该告诉模型它能改关系", locked.contains("relation 字段"))
        assertTrue(locked.contains("锁定"))
    }

    @Test
    fun `unlocked relation teaches the json field`() {
        val text = prompt(RelationProfile(RelationKind.FRIEND))
        assertTrue("要教模型怎么填 relation", text.contains("relation 字段"))
        assertTrue("要给出合法类型名", text.contains("BESTIE") || text.contains("LOVER"))
        assertFalse("协议不应再包含 delta", text.contains("\"delta\""))
    }

    @Test
    fun `prompt teaches both promotion and breakup downgrade`() {
        val text = prompt(RelationProfile(RelationKind.LOVER))
        assertTrue("要讲升格时机", text.contains("升格"))
        assertTrue(text.contains("在一起吧"))
        assertTrue("要讲降格时机", text.contains("降格"))
        assertTrue("要覆盖分手", text.contains("分手"))
        assertTrue("要覆盖绝交", text.contains("绝交"))
        assertTrue("要覆盖降级目标类型", text.contains("STRANGER") && text.contains("ENEMY"))
    }

    @Test
    fun `user breakup downgrades lover to stranger without numeric gate`() {
        assertFalse(
            "旧的类型跳跃门槛不该拦分手降级",
            RelationRules.canJumpTo(RelationKind.LOVER, RelationKind.STRANGER) != null,
        )
        val (after, _) = RelationRules.apply(
            RelationProfile(RelationKind.LOVER),
            RelationDirective(kind = RelationKind.STRANGER, reason = "用户说分手，以后别联系了"),
            RelationPolicy(),
            recentUserTexts = listOf("我们分手吧，以后别联系了"),
        )
        assertTrue("分手后称谓应变成陌生人", after.kind == RelationKind.STRANGER)
    }
}
