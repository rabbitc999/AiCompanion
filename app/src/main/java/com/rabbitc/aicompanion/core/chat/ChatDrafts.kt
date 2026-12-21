package com.rabbitc.aicompanion.core.chat

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 聊天草稿：未发送的正文 + 待发附件，按会话存本机。
 *
 * 为什么文字和附件分两个 key：文字每敲一个字就写一次，附件里有图片的 base64（可能好几 MB），
 * 凑在一起写会让输入卡；分开后只有附件增删才动那份大 JSON。
 *
 * 为什么不落数据库：草稿是「还没发生的消息」，不该进 messages / attachments 的查询链路，
 * 也不该被摘要、历史、备份带进去；一个 SP 足够，卸载即走。
 */
object ChatDrafts {
    private const val PREFS = "chat_drafts"
    private const val TEXT_PREFIX = "text_"
    private const val ITEMS_PREFIX = "items_"
    private val json = Json { ignoreUnknownKeys = true }

    /** 草稿里的一个附件。字段和 ChatViewModel.PendingAttachment 一一对应，不直接序列化后者免得耦合 UI 层。 */
    @Serializable
    data class DraftAttachment(
        val id: Long,
        val path: String,
        val dataUrls: List<String> = emptyList(),
        /** 文件名，空 = 图片。 */
        val name: String = "",
        /** FileDoc.Kind.name，空 = 图片。 */
        val kind: String = "",
        val pages: Int = 0,
        val remoteFileId: String = "",
        val text: String = "",
    ) {
        val isFile: Boolean get() = name.isNotBlank()
    }

    data class Draft(val text: String, val items: List<DraftAttachment>) {
        val isEmpty: Boolean get() = text.isBlank() && items.isEmpty()

        /** 会话列表的那行预览：有正文用正文，否则描述附件。 */
        val preview: String
            get() {
                if (text.isNotBlank()) return text.trim().replace('\n', ' ')
                if (items.isEmpty()) return ""
                val parts = mutableListOf<String>()
                val images = items.count { !it.isFile }
                if (images > 0) parts += if (images == 1) "[图片]" else "[$images 张图片]"
                items.filter { it.isFile }.forEach { parts += "[文件: ${it.name}]" }
                return parts.joinToString(" ")
            }
    }

    /**
     * 生成单聊会话键。
     * @param companionId 角色 id
     */
    fun singleKey(companionId: Long): String = "s_$companionId"
    /**
     * 生成群聊会话键。
     * @param conversationId 会话 id
     */
    fun groupKey(conversationId: Long): String = "g_$conversationId"

    /**
     * 加载。
     * @param context 上下文
     * @param key 键名
     */
    fun load(context: Context, key: String): Draft {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val text = prefs.getString(TEXT_PREFIX + key, "").orEmpty()
        val raw = prefs.getString(ITEMS_PREFIX + key, "").orEmpty()
        val items = if (raw.isBlank()) emptyList() else runCatching {
            json.decodeFromString(ListSerializer(DraftAttachment.serializer()), raw)
        }.getOrDefault(emptyList())
        return Draft(text, items)
    }

    /**
     * 保存文本内容。
     * @param context 上下文
     * @param key 键名
     * @param text 文本
     */
    fun saveText(context: Context, key: String, text: String) {
        edit(context).putString(TEXT_PREFIX + key, text).apply()
    }

    /**
     * 保存条目列表。
     * @param context 上下文
     * @param key 键名
     * @param items 条目列表
     */
    fun saveItems(context: Context, key: String, items: List<DraftAttachment>) {
        val raw = if (items.isEmpty()) "" else json.encodeToString(ListSerializer(DraftAttachment.serializer()), items)
        edit(context).putString(ITEMS_PREFIX + key, raw).apply()
    }

    /**
     * 清空。
     * @param context 上下文
     * @param key 键名
     */
    fun clear(context: Context, key: String) {
        edit(context).remove(TEXT_PREFIX + key).remove(ITEMS_PREFIX + key).apply()
    }

    /** 会话列表用：一次读出所有非空草稿，按内部 key 索引。 */
    fun all(context: Context): Map<String, Draft> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.all.keys.asSequence()
            .filter { it.startsWith(TEXT_PREFIX) || it.startsWith(ITEMS_PREFIX) }
            .map { it.removePrefix(TEXT_PREFIX).removePrefix(ITEMS_PREFIX) }
            .distinct()
            .map { it to load(context, it) }
            .filter { !it.second.isEmpty }
            .toMap()
    }

    /**
     * 编辑文本。
     * @param context 上下文
     */
    private fun edit(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
}
