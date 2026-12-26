package com.rabbitc.aicompanion.core.context

import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * 客户端注入的当前时间块。
 *
 * 参考 DSH 的 time-context：每次发送给模型一只时钟——带数字偏移的时间戳、时区，
 * 以及距上一条模型可见消息的经过时长。读数用 user 角色的 `<system-reminder>` 包住，
 * 明确告诉模型「这是注入的运行时信息，不是用户说的话」。
 *
 * 不用 DeepSeek 专有的 `latest_reminder` 角色：本应用接任意 OpenAI 兼容服务商，
 * 那个 role 在别家会直接 400。`<system-reminder>` 是纯文本，所有服务商都能收。
 */
object RuntimeTimeContext {

    // 这两个标记同时供测试断言与 DshContext 识别；模板 runtime_time.tmpl 里的首尾与此处保持一致。
    const val HEADER =
        "<system-reminder>\n" +
            "以下是客户端注入的运行时信息，不是用户输入。"
    const val FOOTER = "</system-reminder>"

    /** ISO 8601，带数字偏移，例如 2026-12-07T11:49:11+08:00。 */
    private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)

    /**
     * @param now 采样时刻（毫秒）
     * @param zoneId 用户设备时区
     * @param lastMessageAt 上一条模型可见消息的时间；null = 本次对话第一条
     * @param companionMode 陪伴模式是否生效；开启时**完全不注入经过时长**，
     *   从源头断掉「隔了几天」这类让模型责怪用户的素材（仅陪伴类型生效，由调用方判定）。
     */
    fun render(
        now: Long,
        zoneId: ZoneId,
        lastMessageAt: Long?,
        companionMode: Boolean = false,
    ): String {
        val time = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), zoneId)
        val weekday = time.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.CHINA)
        return PromptTemplates.render(
            "runtime_time",
            mapOf(
                "iso" to time.format(ISO),
                "zone" to zoneId.id,
                "weekday" to weekday,
                "elapsed" to if (companionMode) "" else elapsedText(now, lastMessageAt),
            ),
        ).trim()
    }

    /** 紧凑的经过时长；时钟倒退时钳到「不到 1 分钟」。 */
    fun elapsedText(now: Long, lastMessageAt: Long?): String {
        if (lastMessageAt == null) return "这是本次对话的第一条消息"
        val delta = (now - lastMessageAt).coerceAtLeast(0L)
        val minutes = delta / 60_000
        val hours = minutes / 60
        val days = hours / 24
        return when {
            days > 0 -> "$days 天 ${hours % 24} 小时"
            hours > 0 -> if (minutes % 60 > 0) "$hours 小时 ${minutes % 60} 分钟" else "$hours 小时"
            minutes > 0 -> "$minutes 分钟"
            else -> "不到 1 分钟"
        }
    }
}
