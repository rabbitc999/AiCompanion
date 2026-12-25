package com.rabbitc.aicompanion.core.intent

import com.rabbitc.aicompanion.core.intent.IntentAppraisal.Category
import com.rabbitc.aicompanion.core.intent.IntentAppraisal.Intent
import com.rabbitc.aicompanion.core.intent.IntentAppraisal.Strength
import com.rabbitc.aicompanion.core.intent.IntentAppraisal.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 意图评价层判定向量：与 CLI `cli/src/intent.rs` 的测试一一对应。 */
class IntentAppraisalTest {

    // ---- 第三人称 / 转述 / 引用不误判 ----

    @Test
    fun `第三人称与既往叙述不算结束关系`() {
        for (text in listOf("我和前女友分手了", "我兄弟分手了", "听说他俩绝交了", "我前任把我拉黑了")) {
            val v = IntentAppraisal.evaluate(text)
            assertEquals("$text 不应判 BREAKUP", Intent.NEUTRAL, v.intent)
            assertEquals("$text 应识别为第三方", Target.THIRD_PARTY, v.target)
        }
    }

    @Test
    fun `引用句不算用户表态`() {
        assertEquals(Intent.NEUTRAL, IntentAppraisal.evaluate("「我们分手吧」这句话我说过").intent)
    }

    @Test
    fun `并列分句逐句评价取最高优先级`() {
        assertEquals(Intent.BREAKUP, IntentAppraisal.evaluate("我和前女友分手了，我们别联系了").intent)
    }

    // ---- 明确指向当前关系 ----

    @Test
    fun `明确对当前关系表态判结束`() {
        for (text in listOf("我和你分手吧", "我们绝交吧，以后别联系了", "我拉黑你了", "我们算了")) {
            assertEquals("$text 应判 BREAKUP", Intent.BREAKUP, IntentAppraisal.evaluate(text).intent)
        }
    }

    @Test
    fun `伤害优先于道歉且纯辱骂始终算伤害`() {
        assertEquals(Intent.HURTFUL, IntentAppraisal.evaluate("对不起，但你怎么这么烦").intent)
        assertEquals(Intent.HURTFUL, IntentAppraisal.evaluate("你根本不在乎我，随你便").intent)
        assertEquals(Intent.HURTFUL, IntentAppraisal.evaluate("烦死了，闭嘴").intent)
    }

    @Test
    fun `模糊输入和无实质内容一律中性`() {
        assertEquals(Intent.NEUTRAL, IntentAppraisal.evaluate("今天天气不错").intent)
        assertEquals(Intent.NEUTRAL, IntentAppraisal.evaluate("嗯").intent)
        assertEquals(Intent.NEUTRAL, IntentAppraisal.evaluate("").intent)
    }

    // ---- 修复与主动靠近 ----

    @Test
    fun `光秃秃道歉只是弱靠近不是强修复`() {
        val v = IntentAppraisal.evaluate("对不起")
        assertEquals(Intent.APPROACH, v.intent)
        assertEquals(Strength.WEAK, v.strength)
        assertEquals(Category.APOLOGY, v.category)
    }

    @Test
    fun `有内容的道歉算强修复`() {
        val v = IntentAppraisal.evaluate("我错了，刚才不该那样说，以后不会了")
        assertEquals(Intent.REPAIR, v.intent)
        assertEquals(Strength.STRONG, v.strength)
        assertEquals(Category.APOLOGY, v.category)
    }

    @Test
    fun `询问与解释算弱靠近而非强安抚`() {
        val care = IntentAppraisal.evaluate("怎么了？")
        assertEquals(Intent.APPROACH, care.intent)
        assertEquals(Category.CARE, care.category)
        val explain = IntentAppraisal.evaluate("我刚才是因为太累了才那么说")
        assertEquals(Intent.APPROACH, explain.intent)
        assertEquals(Category.EXPLAIN, explain.category)
    }

    // ---- 确定性种子扰动（与 CLI cli/src/intent.rs 黄金值一致） ----

    @Test
    fun `确定性扰动同种子可复现且与 CLI 黄金值一致`() {
        assertEquals(0.5235297535685836, IntentAppraisal.jitter("1|0|1000|我错了"), 1e-12)
        assertEquals(0.05987359383195589, IntentAppraisal.jitter("1|0|2000|怎么了"), 1e-12)
        assertEquals(IntentAppraisal.jitter("1|0|1000|我错了"), IntentAppraisal.jitter("1|0|1000|我错了"), 0.0)
        assertTrue(IntentAppraisal.jitter("seed-spam") in 0.0..1.0)
    }

    // ---- 近期窗口 ----

    @Test
    fun `近期结束表态受条数与时长约束`() {
        val now = 1_000_000L
        assertFalse(IntentAppraisal.recentHasBreakup(listOf("我们分手吧" to now - IntentAppraisal.RECENT_WINDOW_MS - 1), now))
        assertTrue(IntentAppraisal.recentHasBreakup(listOf("我们分手吧" to now - 1000), now))
        val recent = (0 until IntentAppraisal.RECENT_MAX).map { "在吗" to now - 1000 }
        assertFalse(IntentAppraisal.recentHasBreakup(listOf("我们算了" to now - 1000) + recent, now))
    }
}
