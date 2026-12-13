package com.rabbitc.aicompanion.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 低余额提醒的阈值、服务归属与温暖文案口径。 */
class LowBalanceAlertTest {

    private fun info(yuan: String, currency: String = "CNY", available: Boolean = true) =
        BalanceInfo(
            available = available,
            items = listOf(
                BalanceInfo.BalanceItem(
                    currency = currency,
                    total = yuan,
                    granted = "0",
                    toppedUp = yuan,
                ),
            ),
        )

    @Test
    fun `threshold is strict - 0_10 is not low but 0_09 is`() {
        assertTrue(LowBalanceAlert.isLow(info("0.09")))
        assertFalse(LowBalanceAlert.isLow(info("0.10")))
        assertFalse(LowBalanceAlert.isLow(info("110.00")))
    }

    @Test
    fun `blank currency counts as CNY but foreign currency is ignored`() {
        assertEquals(0.05, LowBalanceAlert.cnyBalance(info("0.05", currency = ""))!!, 1e-9)
        assertFalse(LowBalanceAlert.isLow(info("0.05", currency = "USD")))
    }

    @Test
    fun `unavailable or unparsable balance never triggers a warning`() {
        assertFalse(LowBalanceAlert.isLow(info("0.01", available = false)))
        assertFalse(LowBalanceAlert.isLow(info("garbage")))
        assertEquals(null, LowBalanceAlert.cnyBalance(BalanceInfo(true, emptyList())))
    }

    @Test
    fun `unbound bots use default provider and bound bots use theirs`() {
        val bots = listOf(
            LowBalanceAlert.BoundBot(1, 0),   // 走默认
            LowBalanceAlert.BoundBot(2, 0),
            LowBalanceAlert.BoundBot(3, 7),   // 显式绑定
            LowBalanceAlert.BoundBot(4, 7),
        )
        val inUse = LowBalanceAlert.inUseProviders(bots, defaultProviderId = 5)
        assertEquals(listOf(1L, 2L), inUse[5L])
        assertEquals(listOf(3L, 4L), inUse[7L])
        assertEquals(2, inUse.size)
    }

    @Test
    fun `warm message names the bots amount and feeding without cold words`() {
        val msg = LowBalanceAlert.warmMessage(listOf("小满", "阿糖"), 0.08)
        assertTrue(msg.contains("小满"))
        assertTrue(msg.contains("阿糖"))
        // 1.5.10 起文案不再报具体余额，只提醒投喂
        assertFalse(msg.contains("¥"))
        assertTrue(msg.contains("投喂"))
        assertTrue(msg.contains("Ta们可能"))
        assertFalse(msg.contains("错误"))
        assertFalse(msg.contains("警告"))
        assertFalse(msg.contains("请充值"))
    }

    @Test
    fun `single bot uses singular pronoun and long list is capped at three`() {
        assertTrue(LowBalanceAlert.warmMessage(listOf("小满"), 0.01).contains("Ta可能"))
        val many = LowBalanceAlert.warmMessage(listOf("甲", "乙", "丙", "丁"), null)
        assertTrue(many.contains("等"))
        assertFalse(many.contains("丁"))
    }
}
