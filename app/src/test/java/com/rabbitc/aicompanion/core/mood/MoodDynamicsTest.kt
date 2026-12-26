package com.rabbitc.aicompanion.core.mood

import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.intent.IntentAppraisal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.E

class MoodDynamicsTest {

    private val profile = MoodProfile.from("{}") // 中性：homeV=0.15, τ=90 分钟

    @Test
    fun `衰减读取时惰性算且回到角色基线`() {
        val event = MoodEventEntity(
            companionId = 1,
            at = 0, v = -0.85, a = 0.9, tension = 0.2, why = "我觉得她不在乎我",
        )
        val state = MoodDynamics.at(listOf(event), profile, 90L * 60 * 1000)
        assertEquals(0.15 + (-1.0 / E), state.v, 0.01)
        assertTrue(state.v > event.v) // 往基线回弹
    }

    @Test
    fun `why expires after twice tau while tension decays slowly`() {
        val event = MoodEventEntity(
            companionId = 1,
            at = 0, v = -0.8, a = 0.9, tension = 0.9,
            why = "我觉得她偏心", cause = "对方",
        )
        // 1 个 τ：理由仍在，张力只回落一点点（比 v/a 慢）
        val oneTau = MoodDynamics.at(listOf(event), profile, 90L * 60 * 1000)
        assertTrue("一个 τ 内理由还有效", oneTau.why.contains("偏心"))
        assertTrue("张力退得比心情慢", oneTau.tension > 0.5)
        assertTrue("心情已明显回弹", oneTau.v > -0.5)

        // 超过 2τ：理由清空、张力继续下降
        val late = MoodDynamics.at(listOf(event), profile, 200L * 60 * 1000)
        assertEquals("几小时前的旧评价不该再进 prompt", "", late.why)
        assertTrue("张力随时间自然回落", late.tension < oneTau.tension)
    }

    @Test
    fun `client appraisal records hurt and apology without model directive`() {
        val neutral = MoodDynamics.at(emptyList(), profile, 0)
        // 明确伤害 → 客户端直接记一条负向事件，不必等模型填 mood
        val hurt = MoodDynamics.appraiseInput(neutral, "你根本不在乎我，随你便", profile, 1000)
        assertNotNull(hurt)
        assertTrue(hurt!!.v < neutral.v)
        assertTrue(hurt.tension > neutral.tension)
        assertEquals("对方", hurt.cause)
        assertFalse("评价理由不带内部前缀", hurt.why.contains("[INTENT:"))

        // 明确道歉 → 记缓和
        val sorry = MoodDynamics.appraiseInput(neutral, "对不起，我刚才不该那样说", profile, 2000)
        assertNotNull(sorry)
        assertTrue(sorry!!.v > neutral.v)

        // 模糊输入不记
        assertNull(MoodDynamics.appraiseInput(neutral, "今天天气不错", profile, 3000))
    }

    @Test
    fun `变化太小不落记录`() {
        val current = MoodDynamics.at(emptyList(), profile, 0)
        val event = MoodDynamics.applyDirective(
            current, MoodDirective(v = 0.2, a = 0.4), profile, 0, emptyList(),
        )
        assertNull(event)
    }

    @Test
    fun `同一评价重复触发第二次起减半`() {
        val now = 1_000L
        val current = MoodDynamics.at(emptyList(), profile, now)
        val directive = MoodDirective(v = -0.2, a = 0.6, why = "我觉得她根本不在乎我")
        val first = MoodDynamics.applyDirective(current, directive, profile, now, emptyList())
        assertNotNull(first)

        val afterFirst = MoodDynamics.at(listOf(first!!), profile, now + 1000)
        val second = MoodDynamics.applyDirective(
            afterFirst, MoodDirective(v = -0.55, a = 0.6, why = directive.why),
            profile, now + 1000, listOf(first),
        )
        assertNotNull(second)
        val firstDelta = first.v - current.v
        val secondDelta = second!!.v - afterFirst.v
        assertEquals(firstDelta / 2, secondDelta, 0.001)
    }

    @Test
    fun `确定性种子扰动让张力回落不固定但可复现`() {
        val a = IntentAppraisal.jitter("1|0|1000|我错了")
        val b = IntentAppraisal.jitter("1|0|1000|我错了")
        val c = IntentAppraisal.jitter("1|0|2000|怎么了")
        assertEquals(a, b, 0.0)
        assertTrue("种子不同应产生不同扰动", kotlin.math.abs(a - c) > 0.001)
        assertTrue(a in 0.0..1.0)

        val f1 = MoodDynamics.approachTensionFactor(profile, "1|0|1000|我错了")
        val f2 = MoodDynamics.approachTensionFactor(profile, "1|0|2000|怎么了")
        assertEquals(f1, MoodDynamics.approachTensionFactor(profile, "1|0|1000|我错了"), 0.0)
        assertTrue("回落系数应随种子变化", kotlin.math.abs(f1 - f2) > 0.001)
        assertTrue(f1 in 0.78..0.96)
    }

    @Test
    fun `旧库事件里的内部证据前缀不进 prompt`() {
        val event = MoodEventEntity(
            companionId = 1, at = 0, v = -0.4, a = 0.6, tension = 0.5,
            why = "[INTENT:WEAK:CARE]对方还在主动靠近", cause = "对方",
        )
        val state = MoodDynamics.at(listOf(event), profile, 1000)
        assertEquals("对方还在主动靠近", state.why)
        assertFalse(state.why.contains("[INTENT:"))
    }
}
