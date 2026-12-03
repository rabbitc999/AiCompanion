package com.rabbitc.aicompanion.core.group

import android.content.Context
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File

/**
 * 群聊试跑（**只在 debug 包存在**，AGENTS.md §11.11 的 M0 验收工具）。
 *
 * 选 2～3 个角色 + 一句开场 → 连跑 [rounds] 轮（默认 20）→ 整段对话存成 txt 并打 logcat。
 * 内容好不好是唯一验收标准：**20 轮读下来不尴尬** 才往下做 UI。
 */
class GroupTrialRunner(private val context: Context) {

    data class Trial(
        val conversationId: Long,
        val title: String,
        val topic: String,
        val members: List<String>,
    )

    /** 新建一个临时群：第一个角色当主持人，其余常驻。 */
    suspend fun create(companionIds: List<Long>, topic: String): Trial? {
        if (companionIds.size < 2) return null
        val db = AppDatabase.get(context)
        val companions = companionIds.mapNotNull { db.companionDao().getById(it) }
        if (companions.size < 2) return null
        val title = label(companions.map { it.name })
        val conversationId = db.conversationDao().upsert(
            ConversationEntity(
                companionId = 0,
                title = title,
                type = ConversationEntity.TYPE_GROUP,
                topic = topic,
                // 试跑要 20 轮，群聊默认 12 轮上限在这里故意放宽
                maxRounds = ConversationEntity.MAX_ROUNDS_LIMIT,
            ),
        )
        db.groupMemberDao().upsertAll(
            companions.mapIndexed { index, c ->
                GroupMemberEntity(
                    conversationId = conversationId,
                    companionId = c.id,
                    role = if (index == 0) GroupRole.HOST else GroupRole.MEMBER,
                    stance = GroupPromptAssembler.stanceOrDefault("", c.personalityJson),
                    sortOrder = index,
                )
            },
        )
        return Trial(conversationId, title, topic, companions.map { it.name })
    }

    /**
     * 人类说一句 → 群里接着聊；攒够 [rounds] 条机器人发言就停。
     * 之后每次「人类发言」是一句「（继续说）」的空开场——试跑要的是一口气 20 轮。
     */
    fun run(trial: Trial, opening: String, rounds: Int = 20): Flow<GroupEvent> = flow {
        val db = AppDatabase.get(context)
        val engine = GroupEngines.create(db)
        var produced = 0
        var first = true
        while (produced < rounds) {
            val text = if (first) opening else "（继续说，别停）"
            first = false
            val human = engine.appendHumanMessage(trial.conversationId, text)
            val mentions = parseMentions(human.mentions)
            engine.startRound(GroupRun(trial.conversationId, initialTurnIndex = produced), mentions).collect { event ->
                if (event is GroupEvent.Message && produced < rounds) produced++
                emit(event)
            }
        }
    }

    /** 把整个会话导出成 txt 方便逐句读（验收看文本，不看界面）。 */
    suspend fun export(trial: Trial): File {
        val db = AppDatabase.get(context)
        val messages = db.messageDao().getByConversation(trial.conversationId)
        val sb = StringBuilder()
        sb.append("群聊试跑 · ${trial.title}\n话题：${trial.topic}\n成员：${trial.members.joinToString("、")}\n\n")
        messages.forEach { m ->
            val who = when {
                m.role == "system" -> "系统"
                m.senderId == 0L -> "我"
                else -> m.senderName.ifBlank { "成员" }
            }
            sb.append("[$who] ${m.content}\n")
        }
        val file = File(context.getExternalFilesDir(null) ?: context.filesDir, "group_trial.txt")
        file.parentFile?.mkdirs()
        runCatching { file.writeText(sb.toString()) }
        return file
    }

    companion object {
        /** 默认群名 = 成员名用「、」连接，超 12 字省略中间。 */
        fun label(names: List<String>): String {
            val joined = names.joinToString("、")
            if (joined.length <= 12 || names.size < 2) return joined.take(24)
            val half = (names.size + 1) / 2
            return names.take(half).joinToString("、") + "…" + names.drop(half).joinToString("、")
        }

        fun parseMentions(raw: String): List<Long> =
            raw.trim().removePrefix("[").removeSuffix("]")
                .split(",")
                .mapNotNull { it.trim().toLongOrNull() }
    }
}
