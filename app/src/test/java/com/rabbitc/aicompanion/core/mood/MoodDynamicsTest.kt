package com.rabbitc.aicompanion.core.mood

import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.data.db.MoodEventKind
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
    fun `重度沉默要哄两次`() {
        val silence = SilenceState(
            active = true, startedAt = 0, endsAt = 600_000,
            sootheCount = 1, severity = 0.8, recovering = false,
        )
        assertFalse(SilenceController.sootheBreaks(silence))
        assertTrue(SilenceController.sootheBreaks(silence.copy(sootheCount = 2)))
        assertTrue(SilenceController.sootheBreaks(silence.copy(severity = 0.4)))
    }
}
