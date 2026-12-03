package com.rabbitc.aicompanion.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.rabbitc.aicompanion.MainActivity
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.getInt
import com.rabbitc.aicompanion.core.data.db.setInt
import com.rabbitc.aicompanion.core.group.GroupEngines
import com.rabbitc.aicompanion.core.group.GroupEvent
import com.rabbitc.aicompanion.core.group.GroupRun
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * 群聊离线推进（AGENTS.md §11.12，M4 的增值点）。
 *
 * 你不在的时候，群在你背后**缓慢地**往前聊：每 15 分钟最多看一次，只有满足
 * 「开关开着 → 不在免打扰时段 → 这个群安静了超过设定时长」三条才会让群里再走 1～2 轮。
 * 然后落一条消息到群里并弹通知——「打开 app 才存在」就变成了「它们一直在那儿」。
 *
 * 几条纪律：
 * - **默认关闭**，开关文案必须写明会消耗额度（设置页「群聊」卡片）；
 * - 只推进**最近更新的一个群**（与 [ProactiveWorker] 一样，不做全群轮询）；
 * - 单次最多走 2 条发言：[GroupLimits.callsPerMember] 压成 1，预算闸自然收手；
 * - 不在后台抽长期记忆、不推进关系阶段。
 */
class GroupProactiveWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val debugOverride = inputData.getLong(KEY_DEBUG_IDLE_MINUTES, 0L)
        val db = AppDatabase.get(applicationContext)
        val settings = db.appSettingsDao()

        if (debugOverride <= 0 && !settings.getBool(KEY_ENABLED, false)) return Result.success()
        val idleMinutes = if (debugOverride > 0) debugOverride.toInt() else settings.getInt(KEY_IDLE_MINUTES, DEFAULT_IDLE_MINUTES)
        if (inQuietHours(settings.getInt("quiet_start_hour", 22), settings.getInt("quiet_end_hour", 8))) {
            return Result.success()
        }

        val group = db.conversationDao().getByType(ConversationEntity.TYPE_GROUP).firstOrNull()
            ?: return Result.success()
        val lastMessage = db.messageDao().lastMessageTimeForConversation(group.id)
            ?: group.updatedAt
        val idleMillis = System.currentTimeMillis() - lastMessage
        if (idleMillis < idleMinutes * 60_000L) return Result.success()

        val engine = GroupEngines.create(db, background = true)
        var spoken = 0
        var line: com.rabbitc.aicompanion.core.data.db.MessageEntity? = null
        runCatching {
            engine.startRound(GroupRun(group.id), emptyList()).collect { event ->
                if (event is GroupEvent.Message && event.message.role == "assistant") {
                    spoken++
                    line = event.message
                }
            }
        }
        val last = line
        if (spoken == 0 || last == null || last.content.isBlank()) return Result.success()

        notify(applicationContext, group, last.senderName, last.content)
        return Result.success()
    }

    private fun inQuietHours(quietStart: Int, quietEnd: Int): Boolean {
        if (quietStart == quietEnd) return false
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        // 跨零点不能写成 hour in 22..8（恒 false）
        return if (quietStart < quietEnd) hour in quietStart until quietEnd else hour >= quietStart || hour < quietEnd
    }

    private fun notify(context: Context, group: ConversationEntity, speaker: String, line: String) {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "群聊继续聊", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context,
            group.id.toInt(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (speaker.isBlank()) group.title else "${group.title} · $speaker"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(line)
            .setStyle(NotificationCompat.BigTextStyle().bigText(line))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    companion object {
        const val CHANNEL_ID = "group_proactive"
        const val NOTIFICATION_ID = 2001
        const val WORK_NAME = "group_proactive_check"

        const val KEY_ENABLED = "group_proactive_enabled"
        const val KEY_IDLE_MINUTES = "group_proactive_idle_minutes"
        const val KEY_LAST_RUN = "group_proactive_last_run"

        const val DEFAULT_IDLE_MINUTES = 120
        private const val KEY_DEBUG_IDLE_MINUTES = "debug_idle_minutes"

        /** 开关：默认关闭，默认每 15 分钟检查一次（WorkManager 的最小周期）。 */
        suspend fun isEnabled(context: Context): Boolean =
            AppDatabase.get(context.applicationContext).appSettingsDao().getBool(KEY_ENABLED, false)

        /** 调试用：立刻按「安静 1 分钟」跑一次后台推进（只有 debug 包的设置页会调）。 */
        fun triggerTest(context: Context) {
            val request = androidx.work.OneTimeWorkRequestBuilder<GroupProactiveWorker>()
                .setInputData(androidx.work.Data.Builder().putLong(KEY_DEBUG_IDLE_MINUTES, 1L).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "group_proactive_test",
                androidx.work.ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        fun schedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (enabled) {
                wm.enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<GroupProactiveWorker>(15, TimeUnit.MINUTES)
                        .setConstraints(
                            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                        )
                        .build(),
                )
            } else {
                wm.cancelUniqueWork(WORK_NAME)
            }
        }
    }
}
