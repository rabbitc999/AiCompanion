package com.rabbitc.aicompanion.core.mood

import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.data.db.MoodEventKind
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
    fun `责任在对方且张力过阈值才允许沉默`() {
        val event = MoodEventEntity(
            companionId = 1,
            at = 0, v = -0.7, a = 0.8, tension = 0.9,
            why = "我觉得她根本不在乎我", cause = "对方",
        )
        val events = listOf(event)
        val state = MoodDynamics.at(events, profile, 0)
        val directive = MoodDirective(v = -0.7, a = 0.8, tension = 0.9, why = event.why, cause = "对方")
        assertTrue(SilenceController.shouldStart(state, directive, profile, 1, events, 0, true))

        val noCause = directive.copy(cause = "自己")
        assertFalse(SilenceController.shouldStart(state, noCause, profile, 1, events, 0, true))
        assertFalse(SilenceController.shouldStart(state, directive, profile, 1, events, 0, false))
    }

    @Test
    fun `哄成功提前结束沉默并留下余温`() {
        val silence = MoodEventEntity(
            companionId = 1,
            at = 0, v = -0.7, a = 0.8, tension = 0.9, why = "不想说话",
            kind = MoodEventKind.SILENCE, durationMin = 10,
        )
        val active = MoodDynamics.at(listOf(silence), profile, 1000)
        assertTrue(active.silence!!.active)

        val soothe = MoodDynamics.soothe(active, 2000, success = true, sootheCount = 0)
        val after = MoodDynamics.at(listOf(silence, soothe), profile, 3000)
        assertFalse(after.silence!!.active)
        assertTrue(after.silence!!.recovering)
        assertTrue(after.tension < 0.3)
    }

    @Test
    fun `沉默冷落二十四小时`() {
        val silence = MoodEventEntity(
            companionId = 1,
            at = 0, v = -0.7, a = 0.8, tension = 0.9,
            kind = MoodEventKind.SILENCE, durationMin = 5,
        )
        assertFalse(SilenceController.canStart(1, listOf(silence), 23L * 60 * 60 * 1000))
        assertTrue(SilenceController.canStart(1, listOf(silence), 25L * 60 * 60 * 1000))
    }

    @Test
    fun `沉默修复靠强修复或累积靠近而非道歉计数`() {
        val started = 0L
        fun event(
            at: Long,
            strength: IntentAppraisal.Strength,
            category: IntentAppraisal.Category,
            tension: Double = 0.85,
        ) = MoodEventEntity(
            companionId = 1, at = at, v = -0.2, a = 0.5, tension = tension,
            why = MoodDynamics.evidenceWhy(strength, category, "对方在主动靠近"),
            kind = MoodEventKind.APPRAISAL,
        )

        // 三句相同「对不起」折叠为一回合，不解锁
        val spam = listOf(
            event(1000, IntentAppraisal.Strength.WEAK, IntentAppraisal.Category.APOLOGY),
            event(2000, IntentAppraisal.Strength.WEAK, IntentAppraisal.Category.APOLOGY),
            event(3000, IntentAppraisal.Strength.WEAK, IntentAppraisal.Category.APOLOGY),
        )
        val spamEvidence = MoodDynamics.repairEvidence(spam, started)
        assertEquals(1, spamEvidence.rounds)
        assertFalse(SilenceController.canRecover(spamEvidence, profile, started, 4000, "seed-spam"))

        // 强修复也需距沉默开始一段确定扰动后的时间（下界 30 秒、上界 120 秒）
        val early = MoodDynamics.repairEvidence(listOf(event(1000, IntentAppraisal.Strength.STRONG, IntentAppraisal.Category.APOLOGY)), started)
        assertFalse(SilenceController.canRecover(early, profile, started, 2000, "seed-early"))
        val late = MoodDynamics.repairEvidence(listOf(event(61_000, IntentAppraisal.Strength.STRONG, IntentAppraisal.Category.APOLOGY)), started)
        assertTrue(SilenceController.canRecover(late, profile, started, 150_000, "seed-late"))

        // 上界保证：最多 5 轮有效主动靠近、跨度 ≥4 分钟必能解锁，与种子无关
        val approach = listOf(
            event(61_000, IntentAppraisal.Strength.WEAK, IntentAppraisal.Category.EXPLAIN),
            event(181_000, IntentAppraisal.Strength.WEAK, IntentAppraisal.Category.CARE),
            event(301_000, IntentAppraisal.Strength.WEAK, IntentAppraisal.Category.SHARE),
            event(421_000, IntentAppraisal.Strength.WEAK, IntentAppraisal.Category.APOLOGY),
            event(541_000, IntentAppraisal.Strength.WEAK, IntentAppraisal.Category.EXPLAIN),
        )
        val evidence = MoodDynamics.repairEvidence(approach, started)
        assertTrue(SilenceController.canRecover(evidence, profile, started, 542_000, "seed-approach"))

        // 中途伤害一票否决
        val hurt = approach + listOf(
            event(542_000, IntentAppraisal.Strength.STRONG, IntentAppraisal.Category.NONE),
            event(650_000, IntentAppraisal.Strength.WEAK, IntentAppraisal.Category.CARE),
        )
        val hurtEvidence = MoodDynamics.repairEvidence(hurt, started)
        assertTrue(hurtEvidence.hasHurtful)
        assertFalse(SilenceController.canRecover(hurtEvidence, profile, started, 651_000, "seed-hurt"))
    }

    @Test
    fun `确定性种子扰动让门槛和张力回落不固定但可复现`() {
        val a = IntentAppraisal.jitter("1|0|1000|我错了")
        val b = IntentAppraisal.jitter("1|0|1000|我错了")
        val c = IntentAppraisal.jitter("1|0|2000|怎么了")
        assertEquals(a, b, 0.0)
        assertTrue("种子不同应产生不同扰动", kotlin.math.abs(a - c) > 0.001)
        assertTrue(a in 0.0..1.0)

        val t1 = SilenceController.recoveryThreshold(profile, "1|0|1000|我错了")
        val t2 = SilenceController.recoveryThreshold(profile, "1|0|2000|怎么了")
        assertEquals(t1, SilenceController.recoveryThreshold(profile, "1|0|1000|我错了"))
        assertTrue("门槛应随种子变化", t1 != t2)
        assertTrue(t1.needRounds in 2..5)
        assertTrue(t1.needSpreadMinutes in 1..4)
        assertTrue(t1.strongMinGapMs in 30_000L..120_000L)

        val f1 = MoodDynamics.approachTensionFactor(profile, "1|0|1000|我错了")
        val f2 = MoodDynamics.approachTensionFactor(profile, "1|0|2000|怎么了")
        assertEquals(f1, MoodDynamics.approachTensionFactor(profile, "1|0|1000|我错了"), 0.0)
        assertTrue("回落系数应随种子变化", kotlin.math.abs(f1 - f2) > 0.001)
        assertTrue(f1 in 0.78..0.96)
    }

    @Test
    fun `证据前缀不进 prompt 且渐进软化最终结束沉默`() {
        val silence = MoodEventEntity(
            companionId = 1, at = 0, v = -0.7, a = 0.8, tension = 0.9, why = "不想说话",
            kind = MoodEventKind.SILENCE, durationMin = 10,
        )
        val events = mutableListOf(silence)
        var tension = 0.9
        var at = 61_000L
        while (tension >= 0.3 && at < 600_000L) {
            tension *= MoodDynamics.APPROACH_TENSION_FACTOR
            events += MoodEventEntity(
                companionId = 1, at = at, v = -0.3, a = 0.6, tension = tension,
                why = MoodDynamics.evidenceWhy(IntentAppraisal.Strength.WEAK, IntentAppraisal.Category.CARE, "对方还在主动靠近"),
                kind = MoodEventKind.APPRAISAL,
            )
            at += IntentAppraisal.MIN_ROUND_GAP_MS
        }
        val state = MoodDynamics.at(events, profile, at)
        assertFalse(state.silence!!.active)
        assertTrue(state.silence!!.recovering)
        assertFalse("内部证据前缀不能进 prompt", state.why.contains(IntentAppraisal.EVIDENCE_PREFIX))
    }
}
