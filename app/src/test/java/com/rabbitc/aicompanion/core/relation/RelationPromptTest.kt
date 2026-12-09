package com.rabbitc.aicompanion.core.relation

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import org.junit.Assert.assertFalse

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提示词里必须同时带上：**性别、关系、好感度**。
 *
 * 用户的原话是「AI 提示词一个带有性别，关系和好感度」。
 * 这三条分散成三段时，模型经常只记住关系称谓、忘掉好感度，
 * 于是出现「自称是情侣但说话像个陌生人」。所以做成一张档案卡一起给。
 */
class RelationPromptTest {

    private fun prompt(profile: RelationProfile, stage: String = "初识"): String {
        val json = RelationCodec.write("""{"styles":["温柔"]}""", profile)
        val companion = CompanionEntity(
            id = 1,
            name = "小雪",
            personalityJson = json,
            relationshipStage = stage,
        )
        return PromptAssembler.buildSystemPrompt(companion, emptyList(), emptyList())
    }

    @Test
    fun `prompt carries gender relation and affinity together`() {
        val text = prompt(
            RelationProfile(
                kind = RelationKind.BESTIE,
                affinity = 62,
                companionGender = "FEMALE",
                userGender = "MALE",
            ),
        )
        // 三条都在
        assertTrue("缺性别", text.contains("你的性别") && text.contains("女"))
        assertTrue("缺对方性别", text.contains("对方的性别") && text.contains("男"))
        assertTrue("缺关系称谓", text.contains("闺蜜"))
        assertTrue("缺好感度数值", text.contains("62"))
        // 而且聚在同一张档案卡里，而不是散在好几段
        assertTrue("缺关系档案标题", text.contains("【关系档案】"))
    }

    @Test
    fun `affinity and relation carry separate meanings`() {
        val text = prompt(RelationProfile(RelationKind.LOVER, 20))
        // 称谓是情侣但好感度低——提示里要说明以好感度为准
        assertTrue(text.contains("情侣"))
        assertTrue("要解释冲突时以好感度为准", text.contains("以好感度为准"))
    }

    @Test
    fun `low affinity makes tone cold even for lover`() {
        val low = prompt(RelationProfile(RelationKind.LOVER, 5))
        assertTrue("低好感度应该是冷淡口径", low.contains("冷淡") || low.contains("保持距离"))
    }

    @Test
    fun `high affinity tone is relaxed and allows silence not clingy`() {
        val high = prompt(RelationProfile(RelationKind.FRIEND, 95))
        // 高好感档位降调：放松、敢说真话、允许沉默，不再把想念/叮嘱当默认口吻
        assertTrue("应该说放松", high.contains("放松"))
        assertTrue("应该允许沉默", high.contains("允许沉默"))
        assertFalse("不该再把想念当默认口吻", high.contains("坦然表达在意与想念"))
        assertFalse("不该再默认叮嘱", high.contains("主动关心对方近况"))
    }

    @Test
    fun `unspecified gender is stated as secret rather than omitted`() {
        val text = prompt(RelationProfile(RelationKind.FRIEND, 50))
        // 没设过 = 秘密：明确说「不要猜测」，比什么都不说更不容易让模型瞎补一个性别
        assertTrue(text.contains("秘密"))
        assertTrue(text.contains("不要猜测"))
    }

    @Test
    fun `locked relation hides the directive instruction`() {
        val locked = PromptAssembler.buildSystemPrompt(
            CompanionEntity(
                id = 1,
                name = "小雪",
                personalityJson = RelationCodec.write("{}", RelationProfile(RelationKind.FRIEND, 50)),
            ),
            emptyList(),
            emptyList(),
            relationLocked = true,
        )
        assertFalse("锁定时不该告诉模型它能改关系", locked.contains("\"delta\""))
        assertTrue(locked.contains("锁定"))
    }

    @Test
    fun `unlocked relation teaches the json field`() {
        val text = prompt(RelationProfile(RelationKind.FRIEND, 50))
        assertTrue("要教模型怎么填 relation", text.contains("relation 字段"))
        assertTrue("要给出合法类型名", text.contains("BESTIE") || text.contains("LOVER"))
    }

    @Test
    fun `prompt teaches both promotion and breakup downgrade`() {
        val text = prompt(RelationProfile(RelationKind.LOVER, 80))
        // 升格：用户表白后照办
        assertTrue("要讲升格时机", text.contains("升格"))
        assertTrue(text.contains("在一起吧"))
        // 降格：分手 / 绝交 / 闺蜜做不下去，也要改称谓
        assertTrue("要讲降格时机", text.contains("降格"))
        assertTrue("要覆盖分手", text.contains("分手"))
        assertTrue("要覆盖绝交", text.contains("绝交"))
        assertTrue("要覆盖降级目标类型", text.contains("STRANGER") && text.contains("ENEMY"))
        assertTrue("情绪上头也能主动降格", text.contains("情绪上头") && text.contains("主动"))
    }

    @Test
    fun `user breakup downgrades lover to stranger without affinity gate`() {
        // 用户明确分手后，规则层不该再用「以前感情好」卡住降级
        assertFalse(
            "高好感度也不能拦分手降级",
            RelationRules.canJumpTo(RelationKind.LOVER, RelationKind.STRANGER, 95) != null,
        )
        assertFalse(
            "高好感度也能变仇人",
            RelationRules.canJumpTo(RelationKind.LOVER, RelationKind.ENEMY, 95) != null,
        )
        val (after, _) = RelationRules.apply(
            RelationProfile(RelationKind.LOVER, 95),
            RelationDirective(kind = RelationKind.STRANGER, delta = -25, reason = "用户说分手，以后别联系了"),
            RelationPolicy(),
        )
        assertTrue("分手后称谓应变成陌生人", after.kind == RelationKind.STRANGER)
        assertTrue("分手后好感度应下降", after.affinity < 95)
    }
}
