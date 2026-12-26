package com.rabbitc.aicompanion.core.context

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 发送时注入的时钟块。
 *
 * 口径参考 DSH time-context：时间戳带偏移和时区、给经过时长、用 `<system-reminder>` 包住；
 * 不用 DeepSeek 专有的 `latest_reminder`，因为本应用要兼容任意 OpenAI 服务商。
 */
class RuntimeTimeContextTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun millis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int = 0,
    ): Long = ZonedDateTime.of(year, month, day, hour, minute, second, 0, zone)
        .toInstant()
        .toEpochMilli()

    @Test
    fun `render carries timestamp zone weekday and elapsed`() {
        val now = millis(2026, 12, 7, 11, 49, 11)
        val text = RuntimeTimeContext.render(now, zone, now - 12 * 60_000)

        assertTrue(text.startsWith(RuntimeTimeContext.HEADER))
        assertTrue(text.endsWith(RuntimeTimeContext.FOOTER))
        assertTrue(text.contains("2026-12-07T11:49:11+08:00"))
        assertTrue(text.contains("Asia/Shanghai"))
        assertTrue(text.contains("星期一"))
        assertTrue(text.contains("距上一条消息：12 分钟"))
    }

    @Test
    fun `companion mode hides long elapsed time`() {
        val now = millis(2026, 12, 7, 11, 49, 11)
        val text = RuntimeTimeContext.render(now, zone, now - 30L * 24 * 3_600_000, companionMode = true)

        assertTrue(text.startsWith(RuntimeTimeContext.HEADER))
        assertTrue(text.endsWith(RuntimeTimeContext.FOOTER))
        assertTrue(text.contains("当前时间：2026-12-07T11:49:11+08:00"))
        assertFalse("陪伴模式不能把 30 天间隔喂给模型", text.contains("距上一条消息"))
        assertFalse(text.contains("30 天"))
    }

    @Test
    fun `first message reports first message instead of elapsed`() {
        val text = RuntimeTimeContext.render(millis(2026, 12, 7, 9, 0, 0), zone, null)

        assertTrue(text.contains("这是本次对话的第一条消息"))
    }

    @Test
    fun `elapsed text uses compact units`() {
        val now = 10_000_000_000L
        assertEquals("不到 1 分钟", RuntimeTimeContext.elapsedText(now, now - 30_000))
        assertEquals("45 分钟", RuntimeTimeContext.elapsedText(now, now - 45 * 60_000))
        assertEquals("3 小时", RuntimeTimeContext.elapsedText(now, now - 3 * 3_600_000))
        assertEquals("3 小时 5 分钟", RuntimeTimeContext.elapsedText(now, now - (3 * 60 + 5) * 60_000))
        assertEquals("2 天 3 小时", RuntimeTimeContext.elapsedText(now, now - (2 * 24 + 3) * 3_600_000))
    }

    @Test
    fun `clock going backwards clamps to under a minute`() {
        assertEquals("不到 1 分钟", RuntimeTimeContext.elapsedText(1_000, 2_000))
    }

    @Test
    fun `plan injects time right before the current message`() {
        val now = millis(2026, 12, 7, 11, 49, 11)
        val history = listOf(
            MessageEntity(id = 1, conversationId = 1, role = "user", content = "早", createdAt = now - 11 * 60_000),
            MessageEntity(id = 2, conversationId = 1, role = "assistant", content = "早呀", createdAt = now - 10 * 60_000),
        )
        val current = MessageEntity(id = 3, conversationId = 1, role = "user", content = "现在几点", createdAt = now)

        val plan = DshContext.assemble(
            companion = CompanionEntity(id = 1, name = "小雪", personalityJson = "{}"),
            relationLocked = false,
            history = history,
            current = current,
            now = now,
            zoneId = zone,
        )

        val time = plan.messages[plan.messages.lastIndex - 1]
        assertEquals("user", time.role)
        assertEquals(plan.timeContext, time.content)
        assertTrue(time.content.contains("当前时间："))
        assertTrue(time.content.contains("10 分钟"))
        assertEquals("现在几点", plan.messages.last().content)
    }

    @Test
    fun `no current message means no time block`() {
        val plan = DshContext.assemble(
            companion = CompanionEntity(id = 1, name = "小雪", personalityJson = "{}"),
            relationLocked = false,
            history = emptyList(),
            current = null,
        )

        assertTrue(plan.timeContext.isBlank())
        assertFalse(plan.messages.any { it.content.contains("当前时间：") })
    }
}
