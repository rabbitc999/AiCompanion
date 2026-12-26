package com.rabbitc.aicompanion.core.mood

/**
 * 主动性的历史开关说明。
 *
 * 情绪系统固定全局启用、不可关闭；老版本遗留的 `mood_enabled`、`proactive_silence_enabled`、
 * `proactive_comfort_enabled` 键均不再读取，留着也不影响行为。
 * 「允许 Ta 已读不回」功能已整体移除：AI 每轮都正常回复，不再有沉默闸门与已读占位。
 */
object ProactivePolicy
