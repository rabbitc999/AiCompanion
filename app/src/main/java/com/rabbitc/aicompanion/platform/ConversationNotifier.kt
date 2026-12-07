package com.rabbitc.aicompanion.platform

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.voice.SpeechText
import com.rabbitc.aicompanion.ui.chat.ChatActivity

/**
 * 新消息系统通知。
 *
 * 主动消息 Worker 和普通聊天回复都走这里：点通知直接落到对应会话，而不是只打开主页。
 * 没有 POST_NOTIFICATIONS 权限就静默跳过，权限在设置页申请。
 */
object ConversationNotifier {

    private const val CHANNEL_ID = "chat_messages"

    fun notifySingle(
        context: Context,
        companionId: Long,
        companionName: String,
        content: String,
        unread: Int = 1,
    ) = notify(
        context = context,
        notificationId = (1000L + companionId).toInt(),
        title = companionName,
        content = content,
        unread = unread,
        intent = ChatActivity.intent(context, companionId),
    )

    fun notifyGroup(
        context: Context,
        conversationId: Long,
        groupTitle: String,
        speaker: String,
        content: String,
        unread: Int = 1,
    ) = notify(
        context = context,
        notificationId = (2000L + conversationId).toInt(),
        title = if (speaker.isBlank()) groupTitle else "$groupTitle · $speaker",
        content = content,
        unread = unread,
        intent = ChatActivity.intentGroup(context, conversationId),
    )

    private fun notify(
        context: Context,
        notificationId: Int,
        title: String,
        content: String,
        unread: Int,
        intent: Intent,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "新消息", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "角色或群聊的新消息"
                    enableVibration(true)
                    setShowBadge(true)
                },
            )
        }
        val open = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // 正文里可能混着画图的 ```svg 源码，通知栏只能显示一行文字，先洗成预览
        val preview = SpeechText.preview(content, 120)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setNumber(unread)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(notificationId, notification)
    }
}
