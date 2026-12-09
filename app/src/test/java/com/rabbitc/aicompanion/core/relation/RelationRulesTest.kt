package com.rabbitc.aicompanion.core.relation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AI 改自己关系的规则测试。
 *
 * 用户的原话是「机器人可以修改自己的关系阶段和关系定义，用户可以设置不能修改」，
 * 所以这里必须同时钉死两件事：**没锁时 AI 确实能改**，**锁上后 AI 一点都改不动**。
 */
class RelationRulesTest {

    // ---------------------------------------------------------------- 解析

    @Test
    fun `sentinel is stripped from the reply body`() {
        val (body, d) = RelationDirective.parseAndStrip(
            "今天这顿我请。\n<<REL:delta=3,reason=你请我吃饭>>",
        )
        assertEquals("今天这顿我请。", body)
        assertNotNull(d)
        assertEquals(3, d!!.delta)
        assertFalse("正文里不能残留哨兵", body.contains("<<REL"))
    }

    @Test
    fun `sentinel always stripped even when unparsable`() {
        // 解析失败也必须删掉——否则用户会在气泡里看到 <<REL:...>>
        val (body, d) = RelationDirective.parseAndStrip("好的\n<<REL:乱写>>")
        assertEquals("好的", body)
        assertNull(d)
    }

    @Test
    fun `parse kind by enum name and by label`() {
        val (_, a) = RelationDirective.parseAndStrip("x <<REL:kind=BRO>>")
        assertEquals(RelationKind.BRO, a!!.kind)
        val (_, b) = RelationDirective.parseAndStrip("x <<REL:kind=闺蜜>>")
        assertEquals(RelationKind.BESTIE, b!!.kind)
    }

    @Test
    fun `parse clamps oversized delta to the AI step`() {
        val (_, d) = RelationDirective.parseAndStrip("x <<REL:delta=999>>")
        assertEquals(Affinity.AI_MAX_STEP, d!!.delta)
    }

    @Test
    fun `no sentinel means no directive`() {
        val (body, d) = RelationDirective.parseAndStrip("就是普通的一句话")
        assertEquals("就是普通的一句话", body)
        assertNull(d)
    }

    @Test
    fun `empty directive is treated as none`() {
        val (_, d) = RelationDirective.parseAndStrip("x <<REL:delta=0>>")
        assertNull(d)
    }

    @Test
    fun `relation json leaked into text body is stripped and applied`() {
        // 截图里的事故：模型把本该放 JSON 字段的 relation 塞进正文，被拆成独立气泡显示。
        // 必须既剥掉残留（用户看不到），又把指令解析出来（升格真的生效）。
        val raw = "行，做对象。这回听清楚了？以后别一句一句地问了，我又跑不掉。\n\n" +
            "relation:\n{\"kind\":\"LOVER\",\"delta\":5,\"reason\":\"糖糖再次确认要在一起，答应了就把关系定下来\"}"
        val (body, d) = RelationDirective.parseAndStrip(raw)
        assertEquals("行，做对象。这回听清楚了？以后别一句一句地问了，我又跑不掉。", body.trim())
        assertFalse("正文不能残留 relation 协议", body.contains("relation"))
        assertFalse("正文不能残留 JSON", body.contains("{"))
        assertNotNull(d)
        assertEquals(RelationKind.LOVER, d!!.kind)
        assertEquals(5, d.delta)
        assertTrue(d.reason.contains("糖糖"))
    }

    @Test
    fun `leaked relation json with fenced json and chinese colon is stripped`() {
        val raw = "好的呀\n\n```json\nrelation：{\"delta\":3}\n```"
        val (body, d) = RelationDirective.parseAndStrip(raw)
        assertEquals("好的呀", body.trim())
        assertFalse(body.contains("relation"))
        assertFalse(body.contains("{"))
        assertFalse(body.contains("```"))
        assertNotNull(d)
        assertEquals(3, d!!.delta)
    }

    @Test
    fun `unparsable leaked relation block is still stripped`() {
        // 和旧哨兵一致：解析失败也必须删掉，绝不让协议行漏进气泡
        val (body, d) = RelationDirective.parseAndStrip("好的\nrelation:\n{kind=nonsense}")
        assertEquals("好的", body.trim())
        assertFalse(body.contains("relation"))
        assertNull(d)
    }

    @Test
    fun `ordinary text containing word relation is untouched`() {
        // 不能误伤正常聊天里出现 relation 这个词
        val (body, d) = RelationDirective.parseAndStrip("我们的关系很好，relation 这个词我不喜欢")
        assertEquals("我们的关系很好，relation 这个词我不喜欢", body)
        assertNull(d)
    }

    // ---------------------------------------------------------------- 锁定

    @Test
    fun `locked means AI changes nothing at all`() {
        val current = RelationProfile(RelationKind.FRIEND, 50)
        val directive = RelationDirective(kind = RelationKind.LOVER, delta = 5, reason = "我们在一起吧")
        val (result, note) = RelationRules.apply(current, directive, RelationPolicy(locked = true))
        assertEquals("锁上后关系不能变", current, result)
        assertEquals("锁上后好感度也不能变", 50, result.affinity)
        assertTrue(note.contains("锁定"))
    }

    @Test
    fun `unlocked AI can change score`() {
        val current = RelationProfile(RelationKind.FRIEND, 50)
        val (result, _) = RelationRules.apply(
            current,
            RelationDirective(delta = 4),
            RelationPolicy(locked = false),
        )
        assertEquals(54, result.affinity)
    }

    @Test
    fun `unlocked AI can change kind when allowed`() {
        val current = RelationProfile(RelationKind.FRIEND, 65)
        val (result, _) = RelationRules.apply(
            current,
            RelationDirective(kind = RelationKind.BESTIE, reason = "聊了这么久，算闺蜜了"),
            RelationPolicy(locked = false),
        )
        assertEquals(RelationKind.BESTIE, result.kind)
    }

    // ---------------------------------------------------------------- 跨度

    @Test
    fun `no affinity gate on kind changes`() {
        // 用户明说「不想只做闺蜜，在一起吧」时，代码不再用好感度数字卡住。
        // 是否够成熟由 prompt 软约束交给模型判断。
        assertNull(RelationRules.canJumpTo(RelationKind.STRANGER, RelationKind.LOVER, 5))
        assertNull(RelationRules.canJumpTo(RelationKind.FRIEND, RelationKind.LOVER, 59))
        assertNull(RelationRules.canJumpTo(RelationKind.RIVAL, RelationKind.ENEMY, 30))
    }

    @Test
    fun `same kind is still reported as no change`() {
        assertNotNull(RelationRules.canJumpTo(RelationKind.LOVER, RelationKind.LOVER, 70))
    }

    @Test
    fun `changing kind requires a reason`() {
        val current = RelationProfile(RelationKind.FRIEND, 70)
        val (result, note) = RelationRules.apply(
            current,
            RelationDirective(kind = RelationKind.LOVER, reason = ""),
            RelationPolicy(locked = false),
        )
        assertEquals("没给理由就不改类型", RelationKind.FRIEND, result.kind)
        assertTrue(note.contains("理由"))
    }

    @Test
    fun `kind change can be switched off while score still moves`() {
        val current = RelationProfile(RelationKind.FRIEND, 70)
        val (result, _) = RelationRules.apply(
            current,
            RelationDirective(kind = RelationKind.LOVER, delta = 2, reason = "x"),
            RelationPolicy(locked = false, allowKindChange = false),
        )
        assertEquals("关掉类型变更后类型不动", RelationKind.FRIEND, result.kind)
        assertEquals("但好感度照常", 72, result.affinity)
    }

    // ---------------------------------------------------------------- 边界

    @Test
    fun `kind can jump to enemy with a reason`() {
        val current = RelationProfile(RelationKind.LOVER, 95)
        val (result, _) = RelationRules.apply(
            current,
            RelationDirective(kind = RelationKind.ENEMY, delta = -5, reason = "我们完了"),
            RelationPolicy(),
        )
        assertEquals("有理由就能一步变仇人", RelationKind.ENEMY, result.kind)
        assertEquals("好感度照常变化", 90, result.affinity)
    }

    @Test
    fun `ai can swing affinity sharply but not past the range`() {
        val current = RelationProfile(RelationKind.FRIEND, 50)
        val (up, _) = RelationRules.apply(
            current, RelationDirective(delta = Affinity.AI_MAX_STEP), RelationPolicy(),
        )
        assertEquals(75, up.affinity)
        val (down, _) = RelationRules.apply(
            current, RelationDirective(delta = -Affinity.AI_MAX_STEP), RelationPolicy(),
        )
        assertEquals(25, down.affinity)
    }

    @Test
    fun `score never exceeds range through directives`() {
        var p = RelationProfile(RelationKind.FRIEND, 98)
        repeat(10) {
            p = RelationRules.apply(p, RelationDirective(delta = 5), RelationPolicy()).first
        }
        assertEquals(Affinity.MAX, p.affinity)
    }

    // ---------------------------------------------------------------- 升格表态 / 冷静期

    @Test
    fun `escalation needs recent user commitment when context is given`() {
        val current = RelationProfile(RelationKind.FRIEND, 60)
        val directive = RelationDirective(kind = RelationKind.LOVER, reason = "我觉得可以了")
        // 没表态 → 不升格
        val (no, note) = RelationRules.apply(
            current, directive, RelationPolicy(), listOf("今天天气不错", "你吃饭了吗"),
        )
        assertEquals(RelationKind.FRIEND, no.kind)
        assertTrue(note.contains("表态"))
        // 用户明确表态 → 升格
        val (yes, _) = RelationRules.apply(
            current, directive, RelationPolicy(), listOf("我们在一起吧"),
        )
        assertEquals(RelationKind.LOVER, yes.kind)
        // 不传上下文时保持旧行为（兼容）
        val (legacy, _) = RelationRules.apply(current, directive, RelationPolicy())
        assertEquals(RelationKind.LOVER, legacy.kind)
    }

    @Test
    fun `angry downgrade enters hidden cooldown then really downgrades on second turn`() {
        var p = RelationProfile(RelationKind.LOVER, 80)
        val directive = RelationDirective(kind = RelationKind.STRANGER, delta = -5, reason = "气到不想维持")
        // 第一轮：类型不变，只进隐藏冷静期
        val (first, note1) = RelationRules.apply(
            p, directive, RelationPolicy(), listOf("随便你"),
        )
        assertEquals("第一轮不真降格", RelationKind.LOVER, first.kind)
        assertTrue("冷静期是隐藏的", first.cooldown.active)
        assertTrue(note1.contains("冷一冷"))
        p = first
        // 第二轮：仍负向 → 真降
        val (second, note2) = RelationRules.apply(
            p, directive.copy(delta = -5), RelationPolicy(), listOf("随便你"),
        )
        assertEquals("第二轮真的降格", RelationKind.STRANGER, second.kind)
        assertFalse("降格后冷静期清空", second.cooldown.active)
        assertTrue(note2.contains("连续负向"))
    }

    @Test
    fun `user breakup bypasses cooldown immediately`() {
        val p = RelationProfile(RelationKind.LOVER, 80)
        val (after, _) = RelationRules.apply(
            p,
            RelationDirective(kind = RelationKind.STRANGER, delta = -10, reason = "分手"),
            RelationPolicy(),
            listOf("我们不合适的，分手吧"),
        )
        assertEquals(RelationKind.STRANGER, after.kind)
        assertFalse(after.cooldown.active)
    }

    @Test
    fun `close group converts when stability is enough without user commitment`() {
        // 闺蜜 → 情侣：稳定度够，无需用户表态、不走冷静期
        val steady = RelationProfile(RelationKind.BESTIE, 95, stability = 40)
        val (up, note) = RelationRules.apply(
            steady,
            RelationDirective(kind = RelationKind.LOVER, reason = "处久了自然想在一起"),
            RelationPolicy(),
            listOf("今天天气不错"), // 没有表态
        )
        assertEquals(RelationKind.LOVER, up.kind)
        assertTrue(note.contains("够稳"))

        // 稳定度不够 → 不转，也不进冷静期
        val fresh = RelationProfile(RelationKind.BESTIE, 95, stability = 5)
        val (held, _) = RelationRules.apply(
            fresh,
            RelationDirective(kind = RelationKind.LOVER, reason = "想在一起"),
            RelationPolicy(),
            listOf("我们在一起吧"),
        )
        assertEquals("稳定度不够不转", RelationKind.BESTIE, held.kind)
        assertFalse(held.cooldown.active)
    }

    @Test
    fun `positive delta at max affinity accumulates stability instead of being wasted`() {
        val p = RelationProfile(RelationKind.BESTIE, Affinity.MAX)
        val (after, note) = RelationRules.apply(
            p, RelationDirective(delta = 5), RelationPolicy(),
        )
        assertEquals("好感度封顶", Affinity.MAX, after.affinity)
        assertEquals("正数转稳定度", 5, after.stability)
        assertTrue(note.contains("稳定度"))
        // 负数先扣稳定度
        val (down, _) = RelationRules.apply(after, RelationDirective(delta = -3), RelationPolicy())
        assertEquals(Affinity.MAX, down.affinity)
        assertEquals(2, down.stability)
    }

    @Test
    fun `stability prompt appears from 45 and maxed hint appears at 100`() {
        val base = RelationProfile(RelationKind.FRIEND, 44, stability = 10)
        val low = RelationCodec.volatilePartOfPrompt(base, RelationPolicy())
        assertFalse("未到 45 不提稳定度", low.contains("关系稳定度"))

        val mid = RelationCodec.volatilePartOfPrompt(base.copy(affinity = 45), RelationPolicy())
        assertTrue("45 起提稳定度", mid.contains("关系稳定度"))
        assertFalse(mid.contains("好感度已满"))

        val maxed = RelationCodec.volatilePartOfPrompt(base.copy(affinity = 100), RelationPolicy())
        assertTrue("满档提示别再加数值", maxed.contains("好感度已满"))
    }

    @Test
    fun `cooldown state survives personality json roundtrip`() {
        val withCooldown = RelationProfile(
            RelationKind.LOVER, 80, cooldown = CooldownState(RelationKind.RIVAL, 1),
        )
        val json = RelationCodec.write("{}", withCooldown)
        val back = RelationCodec.read(json)
        assertEquals(RelationKind.RIVAL, back.cooldown.target)
        assertEquals(1, back.cooldown.turns)
        // 退出冷静期后字段被清掉
        val cleared = RelationCodec.write(json, back.copy(cooldown = CooldownState()))
        assertFalse("冷静期退出后不留字段", cleared.contains("relationCooldownTarget"))
    }
}
