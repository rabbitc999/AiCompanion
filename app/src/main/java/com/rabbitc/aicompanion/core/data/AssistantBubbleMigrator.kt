package com.rabbitc.aicompanion.core.data

import androidx.sqlite.db.SupportSQLiteDatabase
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.reply.BubbleSplitter

/**
 * 历史连发迁移：把老版本里「几段话挤在一条气泡」的 AI 回复拆成多条消息。
 *
 * 老模型经常在一条回复里写两三个空行分段，客户端以前按单条落库，于是截图里那种
 * 「三段话一条气泡」。新回复已经由 [BubbleSplitter] 实时拆开；这里把存量消息补齐。
 *
 * **只在 Room 迁移 v15→v16 那一刻执行一次**（见 `AppDatabase.MIGRATION_15_16`）。
 * 迁移完成后冷启动不会再扫描、也没有 bool 标记要判断——老库升级只发生一次，
 * 这比「每次启动扫一遍 + 标记」更干净，也不会因为标记丢失而重复拆。
 *
 * 口径：
 * - 只动单聊的 assistant（群聊发言 senderId != 0，气泡本来就按人分，不碰）；
 * - 第一条保留原 id / 附件 / 关系变化 / 情绪提示 / 引用（否则历史指向会断）；
 * - 后续条只带正文，时间按连发节奏每条 +900ms，附件与协议字段一律清空；
 * - 整个逻辑在 Room 的事务里跑（Migration.migrate 本来就在事务中）；
 * - 拆过的消息不再含空行，重跑天然幂等。
 */
object AssistantBubbleMigrator {

    /** 连发两条之间的间隔，与实时发送保持一致。 */
    private const val GAP_MS = 900L

    /**
     * 纯函数：算出一条旧消息要写成哪几条。无需拆时返回空列表。
     * 抽出来是为了让 JVM 单测能直接验证字段归属，不必起 Room。
     */
    fun plan(message: MessageEntity): List<MessageEntity> {
        if (message.role != "assistant") return emptyList()
        // 群聊消息按成员分气泡，拆开会让「谁说的」失真
        if (message.senderId != 0L) return emptyList()
        val parts = BubbleSplitter.split(message.content)
        if (parts.size <= 1) return emptyList()

        val first = message.copy(content = parts[0])
        val rest = parts.drop(1).mapIndexed { index, part ->
            MessageEntity(
                conversationId = message.conversationId,
                role = "assistant",
                content = part,
                // 附件 / 关系 / 情绪 / 引用只属于第一条，别在连发里重复计数
                attachmentIds = "",
                // 原文已经被分析过一次，拆出来的片段不再重复提取记忆
                analyzed = true,
                createdAt = message.createdAt + GAP_MS * (index + 1),
                senderId = message.senderId,
                senderName = message.senderName,
                turnIndex = message.turnIndex,
            )
        }
        return listOf(first) + rest
    }

    /**
     * 在 Room Migration 内调用：用原生 SQL 把存量消息拆开。
     *
     * 不能走 DAO——Migration 拿到的是 [SupportSQLiteDatabase] 且没有协程作用域。
     * 先把待拆消息读进内存再写，避免边遍历 Cursor 边改同一张表。
     */
    fun migrate(db: SupportSQLiteDatabase) {
        val cursor = db.query(
            "SELECT * FROM messages WHERE role = 'assistant' AND senderId = 0 ORDER BY id ASC",
        )
        val rows = ArrayList<MessageEntity>()
        cursor.use { c ->
            while (c.moveToNext()) {
                rows += MessageEntity(
                    id = c.getLong(c.getColumnIndexOrThrow("id")),
                    conversationId = c.getLong(c.getColumnIndexOrThrow("conversationId")),
                    role = c.getString(c.getColumnIndexOrThrow("role")),
                    content = c.getString(c.getColumnIndexOrThrow("content")),
                    attachmentIds = c.getString(c.getColumnIndexOrThrow("attachmentIds")),
                    analyzed = c.getInt(c.getColumnIndexOrThrow("analyzed")) != 0,
                    favorite = c.getInt(c.getColumnIndexOrThrow("favorite")) != 0,
                    createdAt = c.getLong(c.getColumnIndexOrThrow("createdAt")),
                    senderId = c.getLong(c.getColumnIndexOrThrow("senderId")),
                    senderName = c.getString(c.getColumnIndexOrThrow("senderName")),
                    mentions = c.getString(c.getColumnIndexOrThrow("mentions")),
                    turnIndex = c.getInt(c.getColumnIndexOrThrow("turnIndex")),
                    relationDelta = c.getInt(c.getColumnIndexOrThrow("relationDelta")),
                    moodHint = c.getString(c.getColumnIndexOrThrow("moodHint")),
                    quoteId = c.getLong(c.getColumnIndexOrThrow("quoteId")),
                    quoteSender = c.getString(c.getColumnIndexOrThrow("quoteSender")),
                    quoteTime = c.getLong(c.getColumnIndexOrThrow("quoteTime")),
                    quoteContent = c.getString(c.getColumnIndexOrThrow("quoteContent")),
                )
            }
        }

        var changed = 0
        rows.forEach { message ->
            val planned = plan(message)
            if (planned.isEmpty()) return@forEach

            // 第一条只改正文，其余字段（附件 / 引用 / 情绪 / id）原样保留
            db.execSQL(
                "UPDATE messages SET content = ? WHERE id = ?",
                arrayOf(planned.first().content, message.id),
            )
            // 后续条新建：id 交给 SQLite 自增，协议字段清空
            planned.drop(1).forEach { part ->
                db.execSQL(
                    "INSERT INTO messages (" +
                        "conversationId, role, content, attachmentIds, analyzed, favorite, " +
                        "createdAt, senderId, senderName, mentions, turnIndex, relationDelta, " +
                        "moodHint, quoteId, quoteSender, quoteTime, quoteContent" +
                        ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    arrayOf(
                        part.conversationId, part.role, part.content, part.attachmentIds,
                        if (part.analyzed) 1 else 0, if (part.favorite) 1 else 0,
                        part.createdAt, part.senderId, part.senderName, part.mentions,
                        part.turnIndex, part.relationDelta, part.moodHint, part.quoteId,
                        part.quoteSender, part.quoteTime, part.quoteContent,
                    ),
                )
            }
            changed++
        }
        if (changed > 0) {
            android.util.Log.i("AssistantBubbleMigrator", "v15→v16 已拆分 $changed 条历史回复")
        }
    }
}
