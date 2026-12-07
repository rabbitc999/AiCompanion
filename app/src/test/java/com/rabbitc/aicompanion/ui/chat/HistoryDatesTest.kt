package com.rabbitc.aicompanion.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** 查找聊天记录的日期分组：今天 / 昨天 / 月日 / 跨年。 */
class HistoryDatesTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 7)

    @Test
    fun `labels use today yesterday then month day`() {
        assertEquals("今天", HistoryDates.label(today, today))
        assertEquals("昨天", HistoryDates.label(today.minusDays(1), today))
        assertEquals("12月5日", HistoryDates.label(today.minusDays(2), today))
    }

    @Test
    fun `labels keep the year for older dates`() {
        assertEquals("2025年12月7日", HistoryDates.label(LocalDate.of(2025, 12, 7), today))
    }

    @Test
    fun `timestamp maps to the local day and time`() {
        val ts = ZonedDateTime.of(2026, 12, 7, 18, 5, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(today, HistoryDates.day(ts, zone))
        assertEquals("18:05", HistoryDates.time(ts, zone))
    }
}
