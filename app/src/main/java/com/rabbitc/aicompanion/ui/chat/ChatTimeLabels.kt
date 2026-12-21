package com.rabbitc.aicompanion.ui.chat

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 聊天列表里的时间分隔条。
 *
 * 规则（按微信/QQ 的习惯）：
 *  - 今天 → `14:24`
 *  - 昨天 → `昨天 16:30`
 *  - 一周内 → `周一 23:00`
 *  - 今年更早 → `7月21日 16:00`
 *  - 跨年 → `2021年6月30日 17:00`
 *
 * 分组：相邻两条消息间隔**超过 5 分钟**就在后者上方插一条时间；否则归入上一组，
 * 只在组内第一条上面显示时间。
 */
object ChatTimeLabels {

    /** 超过这个间隔就另起一组。 */
    const val GROUP_GAP_MS = 5 * 60 * 1000L

    private val TIME = DateTimeFormatter.ofPattern("HH:mm")

    /** 组内第一条消息上方显示的时间文本。 */
    fun label(timestamp: Long, now: Long = System.currentTimeMillis()): String {
        val zone = ZoneId.systemDefault()
        val at = Instant.ofEpochMilli(timestamp).atZone(zone)
        val date = at.toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val time = at.format(TIME)
        // 时钟回拨/未来时间一律当「今天」，别显示成负数天数
        val days = ChronoUnit.DAYS.between(date, today)
        return when {
            days <= 0L -> time
            days == 1L -> "昨天 $time"
            days < 7L -> "${weekday(date)} $time"
            date.year == today.year -> "${date.monthValue}月${date.dayOfMonth}日 $time"
            else -> "${date.year}年${date.monthValue}月${date.dayOfMonth}日 $time"
        }
    }

    /**
     * 这条消息是否需要一条新的时间分隔。
     *
     * @param previous 上一条消息的时间；null 表示列表第一条
     */
    fun startsGroup(previous: Long?, current: Long): Boolean =
        previous == null || current - previous > GROUP_GAP_MS

    /**
     * weekday相关处理。
     *
     * @param date date
     * @return String 类型结果
     */
    private fun weekday(date: LocalDate): String {
        val names = "一二三四五六日"
        return "周" + names[date.dayOfWeek.value - 1]
    }
}
