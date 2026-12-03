package com.rabbitc.aicompanion.core.group

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 群聊预算估算与累计用量。
 *
 * 背景：用户反馈「发一条消息 3~4 块」，但真实账单是 ¥0.0042/次调用。
 * 差距的来源是**用户不知道群聊一次发言会触发多少次调用**——
 * 3 人 × 3 = 9 次/轮，感觉上就是「发了一句话，花了 9 句话的钱」。
 *
 * 所以这里钉死的是：估算要**偏保守但不能离谱**，且累计上限必须真的拦住连发。
 */
class GroupBudgetTest {

    @Test
    fun `three members estimate nine calls`() {
        val e = GroupBudget.estimateCalls(memberCount = 3, maxRounds = 12)
        assertEquals(9, e.budgetLimit)
        // 预算闸 9 < 轮数闸 12，实际最多 9 次
        assertEquals(9, e.effectiveCalls)
    }

    @Test
    fun `round limit caps the estimate when it is smaller`() {
        // 5 人 = 15 次预算，但轮数上限只有 6，实际只跑 6 次
        val e = GroupBudget.estimateCalls(memberCount = 5, maxRounds = 6)
        assertEquals(15, e.budgetLimit)
        assertEquals("轮数闸更紧时应取轮数", 6, e.effectiveCalls)
    }

    @Test
    fun `single member gets the per-member budget not the floor`() {
        // 1 人 × 3 = 3，已经高于下限 2，所以取 3。
        // 下限 coerceAtLeast(2) 只在 callsPerMember 被调成 1 时才生效（见下一个用例）。
        val e = GroupBudget.estimateCalls(memberCount = 1, maxRounds = 12)
        assertEquals(3, e.budgetLimit)
    }

    @Test
    fun `floor of two applies when per-member budget is tiny`() {
        // 预算算出来 1 次太抠，一轮连一个成员都问不完，所以要抬到 2
        val e = GroupBudget.estimateCalls(memberCount = 1, callsPerMember = 1, maxRounds = 12)
        assertEquals("下限 2 应生效", 2, e.budgetLimit)
    }

    @Test
    fun `zero members does not crash`() {
        val e = GroupBudget.estimateCalls(memberCount = 0, maxRounds = 12)
        assertTrue("成员数为 0 也不能除零", e.effectiveCalls >= 1)
    }

    @Test
    fun `estimated tokens scale with calls`() {
        val e = GroupBudget.estimateCalls(memberCount = 3, maxRounds = 12)
        assertEquals(9L * GroupBudget.EST_TOKENS_PER_CALL, e.estimatedTokens)
    }

    @Test
    fun `cost uses the real per-call average`() {
        // 0.0042 是修完缓存前缀之后的真实均值，别改成拍脑袋的数
        val e = GroupBudget.estimateCalls(memberCount = 3, maxRounds = 12)
        assertEquals(9 * 0.0042, e.estimatedCost, 1e-9)
    }

    @Test
    fun `usage accumulates and clamps`() {
        val u = GroupBudget.Usage()
        assertFalse(u.exhausted)
        val after = u.spend(9).spend(9)
        assertEquals(18, after.callsUsed)
        assertEquals(GroupBudget.DEFAULT_CALL_LIMIT - 18, after.remaining)
    }

    @Test
    fun `usage never reports negative remaining`() {
        val u = GroupBudget.Usage(callsUsed = 400)
        assertEquals("超额时剩余应为 0，不能是负数", 0, u.remaining)
        assertTrue(u.exhausted)
        assertEquals(1f, u.ratio, 1e-6f)
    }

    @Test
    fun `ratio is clamped to 0 and 1`() {
        assertEquals(0f, GroupBudget.Usage().ratio, 1e-6f)
        assertEquals(1f, GroupBudget.Usage(callsUsed = 9999).ratio, 1e-6f)
    }

    @Test
    fun `spend ignores negative input`() {
        val u = GroupBudget.Usage(callsUsed = 10).spend(-5)
        assertEquals("负数不该把用量减回去", 10, u.callsUsed)
    }

    @Test
    fun `reset clears usage but keeps limit`() {
        val u = GroupBudget.Usage(callsUsed = 250, callLimit = 300).reset()
        assertEquals(0, u.callsUsed)
        assertEquals(300, u.callLimit)
    }

    @Test
    fun `default limit allows normal use before firing`() {
        // 默认 300 次 ≈ 33 轮（每轮 9 次），正常聊天不会撞到
        val rounds = GroupBudget.DEFAULT_CALL_LIMIT / 9
        assertTrue("默认上限至少够 20 轮，否则太吵", rounds >= 20)
    }

    @Test
    fun `default limit cost is small enough to not surprise`() {
        val cost = GroupBudget.estimateCost(GroupBudget.DEFAULT_CALL_LIMIT)
        assertTrue("默认额度对应的钱不该超过一杯奶茶（¥30）", cost < 30.0)
    }
}
