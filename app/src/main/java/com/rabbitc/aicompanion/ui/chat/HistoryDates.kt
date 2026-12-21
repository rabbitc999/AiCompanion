package com.rabbitc.aicompanion.ui.chat

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 查找聊天记录里的日期分组。
 *
 * 单独抽出来是因为「今天 / 昨天 / 12月7日」的口径要稳定：列表分组、日期筛选、空态文案
 * 都得用同一套，不然同一页会出现「今天」和「12-07」两种叫法。
 */
object HistoryDates {

    private val TIME = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * day相关处理。
     *
     * @param timestamp timestamp
     * @param zone zone
     * @return LocalDate 类型结果
     */
    fun day(timestamp: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()

    /**
     * 取相关处理。
     *
     * @param date date
     * @param today today
     * @return String 类型结果
     */
    fun label(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> if (date.year == today.year) {
            "${date.monthValue}月${date.dayOfMonth}日"
        } else {
            "${date.year}年${date.monthValue}月${date.dayOfMonth}日"
        }
    }

    /**
     * 时间相关处理。
     *
     * @param timestamp timestamp
     * @param zone zone
     * @return String 类型结果
     */
    fun time(timestamp: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(timestamp).atZone(zone).format(TIME)
}
