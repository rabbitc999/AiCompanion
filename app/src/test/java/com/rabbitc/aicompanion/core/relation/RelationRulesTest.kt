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
}
