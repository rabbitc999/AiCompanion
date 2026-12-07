package com.rabbitc.aicompanion.core.soul

import com.rabbitc.aicompanion.core.ai.AiServiceResolver
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.getInt
import com.rabbitc.aicompanion.core.data.db.getLong
import com.rabbitc.aicompanion.core.data.db.getString
import com.rabbitc.aicompanion.core.data.db.setInt
import com.rabbitc.aicompanion.core.data.db.setLong
import com.rabbitc.aicompanion.core.data.db.setString
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 重要回复后的画像自动更新。
 *
 * 只在「重要信号 + 开关打开 + 冷却过了 + 当天没超上限」时才多花一次 AUX 调用；
 * 正常闲聊不会触发。失败一律静默——画像更新是锦上添花，不能影响聊天本身。
 */
object SoulUpdater {

    /** 自动更新总开关（默认关闭，避免用户不知情地多花 Token）。 */
    const val KEY_AUTO = "soul_auto_update"

    private const val KEY_LAST_AT = "soul_auto_update_at_"
    private const val KEY_TURNS = "soul_auto_update_turns_"
    private const val KEY_DAY = "soul_auto_update_day"
    private const val KEY_DAY_COUNT = "soul_auto_update_day_count"

    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    /**
     * 每轮回复后调用。
     *
     * @param recentMessages 最近对话（含当前这一轮），用于分析
     * @param newMemories 本轮新抽出的长期记忆，是「重要」的强信号
     * @param relationChanged 本轮关系类型 / 好感度是否变化
     * @param moodChanged 本轮是否记录了情绪事件（|Δv| ≥ 0.15 才会记录）
     * @return 是否真的跑了一次更新
     */
    suspend fun onReply(
        db: AppDatabase,
        companion: CompanionEntity,
        recentMessages: List<MessageEntity>,
        newMemories: List<String>,
        relationChanged: Boolean,
        moodChanged: Boolean,
    ): Boolean {
        val autoEnabled = db.appSettingsDao().getBool(KEY_AUTO, false)
        if (!autoEnabled) return false

        val turnsKey = KEY_TURNS + companion.id
        val turns = db.appSettingsDao().getInt(turnsKey, 0) + 1
        db.appSettingsDao().setInt(turnsKey, turns)

        val important = SoulUpdatePolicy.isImportant(
            newMemoryCount = newMemories.size,
            relationChanged = relationChanged,
            moodChanged = moodChanged,
            turnsSinceUpdate = turns,
        )
        val now = System.currentTimeMillis()
        val lastAt = db.appSettingsDao().getLong(KEY_LAST_AT + companion.id, 0L)
        val day = dayFormat.format(Date(now))
        val storedDay = db.appSettingsDao().getString(KEY_DAY)
        val todayCount = if (storedDay == day) db.appSettingsDao().getInt(KEY_DAY_COUNT, 0) else 0
        val soulEnabled = db.appSettingsDao().getBool("soul_enabled", false)

        if (!SoulUpdatePolicy.canRun(autoEnabled, soulEnabled, important, now, lastAt, todayCount)) {
            return false
        }

        // 先记账再请求：即使模型调用失败，也按一次更新计入冷却，避免失败后立刻重试刷额度
        db.appSettingsDao().setLong(KEY_LAST_AT + companion.id, now)
        db.appSettingsDao().setString(KEY_DAY, day)
        db.appSettingsDao().setInt(KEY_DAY_COUNT, todayCount + 1)
        db.appSettingsDao().setInt(turnsKey, 0)

        return runCatching {
            val endpoint = AiServiceResolver(db).resolve(companion)
            val existing = db.soulInsightDao().getEnabled(companion.id)
            val raw = SoulAnalyzer.analyzeIncremental(endpoint, existing, recentMessages, newMemories)
            SoulStore.apply(
                db = db,
                companionId = companion.id,
                raw = raw,
                validMessageIds = recentMessages.map { it.id }.toSet(),
                respectDisabled = true,
            )
            raw.isNotEmpty()
        }.getOrDefault(false)
    }

    /** 用户刚打开自动更新时把轮数清零，别让之前的旧计数立刻触发一次。 */
    suspend fun resetTurns(db: AppDatabase, companionId: Long) {
        db.appSettingsDao().setInt(KEY_TURNS + companionId, 0)
    }

    /** 上次自动更新时间，0 = 还没跑过（画像页展示用）。 */
    suspend fun lastUpdatedAt(db: AppDatabase, companionId: Long): Long =
        db.appSettingsDao().getLong(KEY_LAST_AT + companionId, 0L)
}
