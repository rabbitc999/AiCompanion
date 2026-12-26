package com.rabbitc.aicompanion.platform

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.rabbitc.aicompanion.core.ai.AiServiceResolver
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.ai.AiClient
import com.rabbitc.aicompanion.core.companion.PersonaSettings
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.getInt
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import com.rabbitc.aicompanion.ui.chat.ConversationPresence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * 主动消息：定期检查是否长时间未互动，满足条件且不在免打扰时段时，
 * 让角色主动发一条很短的消息（写进最新会话）并弹出通知。
 *
 * 空闲阈值以「分钟」为单位（最短 15 分钟、步进 15 分钟）；
 * 调试时可用 [triggerTest] 以 30 秒阈值立即跑一次。
 */
class ProactiveWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    /**
     * 执行后台任务。
     * @return Result
     */
    override suspend fun doWork(): Result {
        val db = AppDatabase.get(applicationContext)
        val settings = db.appSettingsDao()

        // 调试触发：跳过开关 / 免打扰，只把「闲置时长」当成 override 秒数
        val overrideSeconds = inputData.getLong(KEY_IDLE_OVERRIDE_SECONDS, 0L)
        val isTest = overrideSeconds > 0

        if (!isTest && !settings.getBool("proactive_enabled", false)) return Result.success()

        val idleMinutes = settings.getInt("proactive_idle_minutes", 0).let {
            if (it > 0) it else settings.getInt("proactive_idle_hours", 8) * 60
        }
        val quietStart = settings.getInt("quiet_start_hour", 22)
        val quietEnd = settings.getInt("quiet_end_hour", 8)

        if (!isTest && inQuietHours(quietStart, quietEnd)) return Result.success()

        val companion = db.companionDao().getAll().firstOrNull() ?: return Result.success()
        // ---- 角色级主动消息边界 ----
        // 军师只做「用户来问、我来分析」的顾问，不应主动发「想你了」这类伴侣开场白；
        // 关系系统关闭的角色同理不参与关系化主动关怀。
        // 在取角色处早退：连模型请求、插消息与通知都不会发生（调试触发也守这条边界）。
        val personality = companion.personalityJson
        if (PersonaSettings.isAdvisor(personality) || !PersonaSettings.relationEnabledOf(personality)) {
            return Result.success()
        }
        val lastMessageTime = db.messageDao().lastMessageTime(companion.id) ?: return Result.success()
        val idleSeconds = if (isTest) overrideSeconds else (System.currentTimeMillis() - lastMessageTime) / 1000
        val thresholdSeconds = if (isTest) overrideSeconds else idleMinutes * 60L
        if (idleSeconds < thresholdSeconds) return Result.success()

        val text = withContext(Dispatchers.IO) { composeMessage(db, companion, idleSeconds) }
        val content = text.ifBlank { "想你了，回来聊聊天吧" }
        if (text.isNotBlank()) appendMessage(db, companion, text)

        if (!ConversationPresence.isShowingSingle(companion.id)) {
            db.companionDao().addUnread(companion.id)
            ConversationNotifier.notifySingle(
                context = applicationContext,
                companionId = companion.id,
                companionName = companion.name,
                content = content,
            )
        }
        return Result.success()
    }

    /**
     * 是否处于免打扰时段。
     * @param quietStart 输入参数 quietStart
     * @param quietEnd 输入参数 quietEnd
     */
    private fun inQuietHours(quietStart: Int, quietEnd: Int): Boolean {
        if (quietStart == quietEnd) return false
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return if (quietStart < quietEnd) {
            hour in quietStart until quietEnd
        } else {
            hour >= quietStart || hour < quietEnd
        }
    }

    /**
     * 让模型写一句自然的开场白；失败就返回空串，用兜底文案。
     *
     * 只会在非军师且关系开启的角色上调用；情绪开关按角色传入，
     * 避免关掉情绪的陪伴角色仍在主动消息里带情绪 prompt。
     * 陪伴模式生效时，系统提示不注入空闲时长，也不允许催问或责怪。
     */
    private suspend fun composeMessage(db: AppDatabase, companion: CompanionEntity, idleSeconds: Long): String {
        return runCatching {
            val endpoint = AiServiceResolver(db).resolve(companion)
            val system = PromptAssembler.buildSystemPrompt(
                companion,
                // 主动消息也要叫对：「我的信息」里的昵称只进可变区
                userNickname = com.rabbitc.aicompanion.core.user.UserPrefs.nickname(applicationContext),
                moodEnabled = PersonaSettings.moodEnabledOf(companion.personalityJson),
            )
            // 陪伴模式开启时不把「多久没说话」喂给模型，避免主动消息变成催促或责怪；
            // 未开陪伴模式才保留原先的空闲时长描述。
            val nudge = if (PersonaSettings.companionModeAppliesOf(companion.personalityJson)) {
                ChatMessage(
                    "user",
                    "（系统提示：请主动发一条很短的消息，1～2 句，像平时发微信那样自然，" +
                        "可以带一点语气或小动作；不要提到隔了多久，也不要催问或责怪对方，" +
                        "不要提到这是系统提醒。）",
                )
            } else {
                ChatMessage(
                    "user",
                    "（系统提示：对方已经有 ${describeIdle(idleSeconds)} 没有说话了。请主动发一条很短的消息，1～2 句，" +
                        "像平时发微信那样自然，可以带一点语气或小动作，不要提到这是系统提醒。）",
                )
            }
            AiClient()
                .completeChat(
                    endpoint.copy(
                        maxOutputTokens = minOf(endpoint.maxOutputTokens, 160),
                    ),
                    listOf(ChatMessage("system", system), nudge),
                )
                .trim()
        }.getOrDefault("")
    }

    /**
     * 生成空闲状态描述。
     * @param seconds 输入参数 seconds
     */
    private fun describeIdle(seconds: Long): String = when {
        seconds < 60 -> "${seconds} 秒"
        seconds < 3600 -> "${seconds / 60} 分钟"
        else -> "${seconds / 3600} 小时"
    }

    /** 把主动消息写进最新会话（没有会话就建一个），回到聊天页就能看到。 */
    private suspend fun appendMessage(db: AppDatabase, companion: CompanionEntity, text: String) {
        val conversation = db.conversationDao().getLatest(companion.id)
            ?: run {
                val created = ConversationEntity(companionId = companion.id, title = "与${companion.name}的对话")
                val id = db.conversationDao().upsert(created)
                db.conversationDao().getById(id) ?: created.copy(id = id)
            }
        db.messageDao().upsert(
            MessageEntity(conversationId = conversation.id, role = "assistant", content = text),
        )
        db.conversationDao().touch(conversation.id)
    }

    companion object {
        const val CHANNEL_ID = "proactive_messages"
        const val NOTIFICATION_ID = 1001
        const val WORK_NAME = "proactive_check"
        const val TEST_WORK_NAME = "proactive_test"

        private const val KEY_IDLE_OVERRIDE_SECONDS = "idle_override_seconds"

        /** 启用/停用定期检查（每 15 分钟检查一次条件，与最短阈值一致）。 */
        fun schedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (enabled) {
                wm.enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<ProactiveWorker>(15, TimeUnit.MINUTES).build(),
                )
            } else {
                wm.cancelUniqueWork(WORK_NAME)
            }
        }

        /**
         * 调试用：把「闲置阈值」临时设成 [delaySeconds] 秒，延迟同样时长后跑一次检查，
         * 满足条件就给角色插一条主动消息并弹通知。
         */
        fun triggerTest(context: Context, delaySeconds: Long = 30L) {
            val request = OneTimeWorkRequestBuilder<ProactiveWorker>()
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setInputData(
                    Data.Builder().putLong(KEY_IDLE_OVERRIDE_SECONDS, delaySeconds).build(),
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(TEST_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
