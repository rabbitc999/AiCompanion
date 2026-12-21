package com.rabbitc.aicompanion.ui.favorites

import com.rabbitc.aicompanion.core.data.db.FavoriteEntity
import java.time.Instant
import java.time.ZoneId

/**
 * 收藏页的筛选：内容关键词 + 时间窗口，叠加后再交给 [com.rabbitc.aicompanion.core.common.Paging] 分页。
 *
 * 抽成纯函数是为了能单测：时间窗口按「本地自然日」算（今天 = 今天 0 点起），
 * 不是简单的 now-24h——否则凌晨打开「今天」会漏掉昨晚刚收藏的内容。
 */
object FavoritesFilter {

    const val TIME_ALL = 0
    const val TIME_TODAY = 1
    const val TIME_WEEK = 2
    const val TIME_MONTH = 3

    val TIME_LABELS = listOf("全部", "今天", "近 7 天", "近 30 天")

    /**
     * 应用相关处理。
     *
     * @param all all
     * @param query 查询词
     * @param time time
     * @param now now
     * @param zone zone
     * @return List<FavoriteEntity> 类型结果
     */
    fun apply(
        all: List<FavoriteEntity>,
        query: String,
        time: Int,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<FavoriteEntity> {
        val keyword = query.trim()
        val from = if (time == TIME_ALL) Long.MIN_VALUE else startOfDay(now, zone, time)
        return all.filter { favorite ->
            val matchesKeyword = keyword.isBlank() ||
                favorite.content.contains(keyword, ignoreCase = true) ||
                favorite.senderName.contains(keyword, ignoreCase = true)
            matchesKeyword && favorite.savedAt >= from
        }
    }

    /**
     * 启动OfDay。
     *
     * @param now now
     * @param zone zone
     * @param time time
     * @return Long 类型结果
     */
    private fun startOfDay(now: Long, zone: ZoneId, time: Int): Long {
        val daysBack = when (time) {
            TIME_TODAY -> 0L
            TIME_WEEK -> 6L
            TIME_MONTH -> 29L
            else -> 0L
        }
        val start = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone)
        return start.minusDays(daysBack).toInstant().toEpochMilli()
    }
}
