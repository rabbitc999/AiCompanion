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
 * 删除好感度后口径收敛为：**没锁且有理由时 AI 确实能改称谓，锁上后一点都改不动**。
 */
class RelationRulesTest {

    // ---------------------------------------------------------------- 解析

    @Test
    fun `sentinel is stripped from the reply body`() {
        val (body, d) = RelationDirective.parseAndStrip(
            "今天这顿我请。\n<<REL:kind=BRO,reason=你请我吃饭>>",
        )
        assertEquals("今天这顿我请。", body)
        assertNotNull(d)
        assertEquals(RelationKind.BRO, d!!.kind)
        assertEquals("你请我吃饭", d.reason)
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
    fun `legacy delta-only sentinel is stripped and ignored`() {
        val (body, d) = RelationDirective.parseAndStrip("x <<REL:delta=999>>")
        assertEquals("x", body)
        assertNull(d)
    }

    @Test
    fun `no sentinel means no directive`() {
        val (body, d) = RelationDirective.parseAndStrip("就是普通的一句话")
        assertEquals("就是普通的一句话", body)
        assertNull(d)
    }

    @Test
    fun `empty directive is treated as none`() {
        val (_, d) = RelationDirective.parseAndStrip("x <<REL:kind=>>")
        assertNull(d)
    }

    @Test
    fun `relation json leaked into text body is stripped and applied`() {
        // 截图里的事故：模型把本该放 JSON 字段的 relation 塞进正文，被拆成独立气泡显示。
        val raw = "行，做对象。这回听清楚了？\n\n" +
            "relation:\n{\"kind\":\"LOVER\",\"delta\":5,\"reason\":\"糖糖再次确认要在一起\"}"
        val (body, d) = RelationDirective.parseAndStrip(raw)
        assertEquals("行，做对象。这回听清楚了？", body.trim())
        assertFalse("正文不能残留 relation 协议", body.contains("relation"))
        assertFalse("正文不能残留 JSON", body.contains("{"))
        assertNotNull(d)
        assertEquals(RelationKind.LOVER, d!!.kind)
        assertTrue(d.reason.contains("糖糖"))
    }

    @Test
    fun `leaked relation json with fenced json and chinese colon is stripped`() {
        val raw = "好的呀\n\n```json\nrelation：{\"kind\":\"BRO\",\"reason\":\"聊得来\"}\n```"
        val (body, d) = RelationDirective.parseAndStrip(raw)
        assertEquals("好的呀", body.trim())
        assertFalse(body.contains("relation"))
        assertFalse(body.contains("{"))
        assertFalse(body.contains("```"))
        assertNotNull(d)
        assertEquals(RelationKind.BRO, d!!.kind)
    }

    @Test
    fun `unparsable leaked relation block is still stripped`() {
        val (body, d) = RelationDirective.parseAndStrip("好的\nrelation:\n{kind=nonsense}")
        assertEquals("好的", body.trim())
        assertFalse(body.contains("relation"))
        assertNull(d)
    }

    @Test
    fun `ordinary text containing word relation is untouched`() {
        val (body, d) = RelationDirective.parseAndStrip("我们的关系很好，relation 这个词我不喜欢")
        assertEquals("我们的关系很好，relation 这个词我不喜欢", body)
        assertNull(d)
    }

    // ---------------------------------------------------------------- 锁定

    @Test
    fun `locked means AI changes nothing at all`() {
        val current = RelationProfile(RelationKind.FRIEND)
        val directive = RelationDirective(kind = RelationKind.LOVER, reason = "我们在一起吧")
        val (result, note) = RelationRules.apply(current, directive, RelationPolicy(locked = true))
        assertEquals("锁上后关系不能变", current, result)
        assertTrue(note.contains("锁定"))
    }

    @Test
    fun `unlocked AI can change kind when allowed`() {
        val current = RelationProfile(RelationKind.FRIEND)
        val (result, _) = RelationRules.apply(
            current,
            RelationDirective(kind = RelationKind.BESTIE, reason = "聊了这么久，算闺蜜了"),
            RelationPolicy(locked = false),
        )
        assertEquals(RelationKind.BESTIE, result.kind)
    }

    @Test
    fun `delta-only directive changes nothing`() {
        val current = RelationProfile(RelationKind.FRIEND)
        val (result, note) = RelationRules.apply(
            current, RelationDirective(), RelationPolicy(locked = false),
        )
        assertEquals(current, result)
        assertTrue(note.contains("无改类型指令"))
    }

    // ---------------------------------------------------------------- 跨度与理由

    @Test
    fun `no numeric gate on kind changes`() {
        assertNull(RelationRules.canJumpTo(RelationKind.STRANGER, RelationKind.LOVER))
        assertNull(RelationRules.canJumpTo(RelationKind.FRIEND, RelationKind.LOVER))
        assertNull(RelationRules.canJumpTo(RelationKind.RIVAL, RelationKind.ENEMY))
    }

    @Test
    fun `same kind is still reported as no change`() {
        assertNotNull(RelationRules.canJumpTo(RelationKind.LOVER, RelationKind.LOVER))
    }

    @Test
    fun `changing kind requires a reason`() {
        val current = RelationProfile(RelationKind.FRIEND)
        val (result, note) = RelationRules.apply(
            current,
            RelationDirective(kind = RelationKind.LOVER, reason = ""),
            RelationPolicy(locked = false),
        )
        assertEquals("没给理由就不改类型", RelationKind.FRIEND, result.kind)
        assertTrue(note.contains("理由"))
    }

    @Test
    fun `kind change can be switched off`() {
        val current = RelationProfile(RelationKind.FRIEND)
        val (result, note) = RelationRules.apply(
            current,
            RelationDirective(kind = RelationKind.LOVER, reason = "想在一起"),
            RelationPolicy(locked = false, allowKindChange = false),
        )
        assertEquals("关掉类型变更后类型不动", RelationKind.FRIEND, result.kind)
        assertTrue(note.contains("关闭"))
    }

    @Test
    fun `kind can jump to enemy with a reason and user breakup`() {
        val current = RelationProfile(RelationKind.LOVER)
        val (result, _) = RelationRules.apply(
            current,
            RelationDirective(kind = RelationKind.ENEMY, reason = "我们完了"),
            RelationPolicy(),
            listOf("我们绝交吧，以后别联系了"),
        )
        assertEquals("用户明确表态后能一步变仇人", RelationKind.ENEMY, result.kind)
    }

    // ---------------------------------------------------------------- 升格表态 / 降格

    @Test
    fun `escalation needs recent user commitment when context is given`() {
        val current = RelationProfile(RelationKind.FRIEND)
        val directive = RelationDirective(kind = RelationKind.LOVER, reason = "我觉得可以了")
        val (no, note) = RelationRules.apply(
            current, directive, RelationPolicy(), listOf("今天天气不错", "你吃饭了吗"),
        )
        assertEquals(RelationKind.FRIEND, no.kind)
        assertTrue(note.contains("表态"))
        val (yes, _) = RelationRules.apply(
            current, directive, RelationPolicy(), listOf("我们在一起吧"),
        )
        assertEquals(RelationKind.LOVER, yes.kind)
        // 不传上下文时保持兼容行为
        val (legacy, _) = RelationRules.apply(current, directive, RelationPolicy())
        assertEquals(RelationKind.LOVER, legacy.kind)
    }

    @Test
    fun `angry downgrade needs explicit breakup and does not enter cooldown`() {
        val current = RelationProfile(RelationKind.LOVER)
        val directive = RelationDirective(kind = RelationKind.STRANGER, reason = "气到不想维持")
        val (first, note1) = RelationRules.apply(
            current, directive, RelationPolicy(), listOf("随便你"),
        )
        assertEquals("没明确分手不真降格", RelationKind.LOVER, first.kind)
        assertTrue(note1.contains("明确表态"))

        val (after, _) = RelationRules.apply(
            current, directive, RelationPolicy(), listOf("我们分手吧"),
        )
        assertEquals("用户明确分手后降格", RelationKind.STRANGER, after.kind)
    }

    @Test
    fun `close group converts with a reason without user commitment`() {
        // 情侣/闺蜜/死党/基友是亲近组，有理由就能互转，不再要求稳定度
        val current = RelationProfile(RelationKind.BESTIE)
        val (up, note) = RelationRules.apply(
            current,
            RelationDirective(kind = RelationKind.LOVER, reason = "处久了自然想在一起"),
            RelationPolicy(),
            listOf("今天天气不错"),
        )
        assertEquals(RelationKind.LOVER, up.kind)
        assertTrue(note.contains("情侣"))
    }

    @Test
    fun `第三人称分手叙述不放行降格`() {
        val current = RelationProfile(RelationKind.LOVER)
        val directive = RelationDirective(kind = RelationKind.STRANGER, reason = "她好像不想聊了")
        for (text in listOf("我和前女友分手了", "我兄弟分手了", "听说他俩绝交了")) {
            val (result, note) = RelationRules.apply(current, directive, RelationPolicy(), listOf(text))
            assertEquals("$text 不应放行降格", RelationKind.LOVER, result.kind)
            assertTrue(note.contains("明确表态"))
        }
    }
}
