package com.rabbitc.aicompanion.core.group

import android.content.Context
import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.AiException
import com.rabbitc.aicompanion.core.ai.AiServiceResolver
import com.rabbitc.aicompanion.core.data.db.AttachmentEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.QuoteSnapshot
import com.rabbitc.aicompanion.core.reply.ReplyFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 群聊编排（Room 版）。
 *
 * 把 [GroupOrchestrator] 需要的三个接口落到真实数据库上，并把「人类发一句 → 群里接着聊」这条流程
 * 串起来。UI（[com.rabbitc.aicompanion.ui.chat.GroupChatViewModel]）和 debug 试跑页都用它。
 *
 * 三条不能破的规矩（AGENTS.md §11.13）：
 * - **不在群聊里抽长期记忆**、**不推进关系阶段**（私聊的亲密度不该被群聊灌水推高）；
 * - 人类发言后回合计数清零，由调用方把「本轮起点」传进 [startRound]；
 * - 群摘要每 10 轮人类发言增量更新一次（[GroupSummarizer]）。
 */
class GroupChatEngine(
    private val db: AppDatabase,
    /** 文件落库目录（Application context.filesDir）；为空时不落文件，JVM 单测保持原行为。 */
    private val filesDir: File? = null,
    private val resolver: AiServiceResolver = AiServiceResolver(db),
    /** 按端点挑生成器：正常是 [GroupReplyGenerator]，debug 包 baseUrl 为 mock://group 时走假模型。 */
    generatorFactory: ((AiEndpointConfig) -> GroupGenerator)? = null,
    /** 编排参数（后台离线推进用更窄的预算，见 [GroupEngines]）。 */
    limits: GroupLimits = GroupLimits(),
    /** 把消息附件还原成 data-url，让成员能看见群里发的图（见 [GroupEngines]）。 */
    imageResolver: (String) -> List<String> = { emptyList() },
    /** 用户昵称：群里叫用户的方式（设置页「我的信息」）。 */
    userNickname: String = "",
    /** 用户位置 / 天气：进群成员 system 的可变区（见 GroupEngines 直读缓存）。 */
    userLocation: String = "",
    weatherContext: String = "",
    /** 群聊插件工具桥接；不传就没有工具（JVM 单测保持原行为）。 */
    pluginBridge: GroupToolBridge? = null,
    val orchestrator: GroupOrchestrator = GroupOrchestrator(
        store = RoomGroupStore(db, filesDir),
        providers = RoomGroupProvider(db, resolver),
        generator = SwitchedGenerator(
            factory = generatorFactory ?: { GroupReplyGenerator() },
            resolver = resolver,
        ),
        limits = limits,
        onRoundEnd = { conversationId, _, _ -> GroupSummarizer.rollIfDue(db, resolver, conversationId) },
        imageResolver = imageResolver,
        userNickname = userNickname,
        userLocation = userLocation,
        weatherContext = weatherContext,
        pluginBridge = pluginBridge,
    ),
) {

    /** 保存人类这条消息（含 @ 解析结果），返回落库后的实体。 */
    /**
     * 人类发言：落库（含 @ 解析与图片附件）。
     *
     * [attachmentIds] 是已经存进 `attachments` 表的附件 id（调用方先拷文件再登记），
     * 和单聊的消息格式一致，所以 [com.rabbitc.aicompanion.ui.chat.GroupChatAdapter] 能直接显示真图。
     */
    suspend fun appendHumanMessage(
        conversationId: Long,
        text: String,
        attachmentIds: List<Long> = emptyList(),
        quote: QuoteSnapshot? = null,
    ): MessageEntity {
        val members = db.groupMemberDao().getByConversation(conversationId)
        val speakers = members.mapNotNull { m ->
            db.companionDao().getById(m.companionId)?.let { c -> Speaker(c.id, c.name, m.role, m.stance) }
        }
        val mentions = MentionParser.parse(text, speakers)
        val message = MessageEntity(
            conversationId = conversationId,
            role = "user",
            content = text,
            senderId = 0,
            senderName = "",
            mentions = if (mentions.isEmpty()) "" else mentions.joinToString(",", "[", "]"),
            turnIndex = 0,
            attachmentIds = attachmentIds.joinToString(",") { it.toString() },
            quoteId = quote?.messageId ?: 0,
            quoteSender = quote?.sender.orEmpty(),
            quoteTime = quote?.time ?: 0,
            quoteContent = quote?.content.orEmpty(),
        )
        val id = db.messageDao().upsert(message)
        // 附件反向登记到消息上（单聊同一套，删除消息时一起清）
        attachmentIds.forEach { aid ->
            db.attachmentDao().getById(aid)?.let { db.attachmentDao().upsert(it.copy(messageId = id)) }
        }
        db.conversationDao().touch(conversationId)
        return message.copy(id = id)
    }

    /** 人类发言之后开一轮（[GroupRun.initialTurnIndex] 由调用方给：人类说话后清零）。 */
    fun startRound(session: GroupRun, mentions: List<Long>) = orchestrator.start(session, mentions)

    suspend fun stop(conversationId: Long) = orchestrator.stop(conversationId)

    fun interrupt(conversationId: Long) = orchestrator.interrupt(conversationId)

    /** 群摘要滚动：每 10 轮人类发言增量更新一次（失败静默，不阻断聊天）。 */
    suspend fun maybeRollSummary(conversationId: Long) {
        runCatching { GroupSummarizer.rollIfDue(db, resolver, conversationId) }
    }

    companion object {
        /** 解析一条消息里的 @（给 UI 复用，规则与落库前完全一致）。 */
        fun mentions(raw: String): List<Long> =
            raw.trim().removePrefix("[").removeSuffix("]")
                .split(",")
                .mapNotNull { it.trim().toLongOrNull() }
    }
}

/** Room 版 [GroupStore]。 */
class RoomGroupStore(
    private val db: AppDatabase,
    /** 文件落库目录；为空（JVM 单测）时 [saveFiles] 返回空，保持原行为。 */
    private val filesDir: File? = null,
) : GroupStore {

    override suspend fun conversation(conversationId: Long): ConversationEntity? =
        db.conversationDao().getById(conversationId)

    override suspend fun members(conversationId: Long): List<GroupMemberEntity> =
        db.groupMemberDao().getByConversation(conversationId)

    override suspend fun companions(ids: Collection<Long>): Map<Long, CompanionEntity> =
        ids.mapNotNull { db.companionDao().getById(it) }.associateBy { it.id }

    override suspend fun history(conversationId: Long, limit: Int): List<MessageEntity> =
        db.messageDao().getLatest(conversationId, limit).asReversed()

    override suspend fun append(message: MessageEntity): MessageEntity {
        val id = db.messageDao().upsert(message)
        return message.copy(id = id)
    }

    override suspend fun touch(conversationId: Long) = db.conversationDao().touch(conversationId)

    /**
     * 群里的文本文件（公式 / 推导写成 md）落成本地附件卡片，和单聊 saveReplyFiles 同一口径：
     * 文件名做路径清洗、内容上限 20 万字，只收纯文本。没有 filesDir（单测）时返回空。
     */
    override suspend fun saveFiles(files: List<ReplyFile>): List<Long> = withContext(Dispatchers.IO) {
        val root = filesDir ?: return@withContext emptyList()
        files.mapIndexedNotNull { index, file ->
            runCatching {
                val dir = File(File(root, "attachments"), "group_out_${System.currentTimeMillis()}_$index")
                    .apply { mkdirs() }
                val safe = file.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60)
                    .ifBlank { "输出_$index.txt" }
                val dest = File(dir, safe)
                dest.writeText(file.content)
                db.attachmentDao().upsert(
                    AttachmentEntity(
                        localPath = dest.absolutePath,
                        mimeType = "text/plain",
                        sizeBytes = dest.length(),
                    ),
                )
            }.getOrNull()
        }
    }

    /** 附件反向登记到消息上（删消息时一起清），和单聊 / 人类发言一致。 */
    override suspend fun attachFilesToMessage(ids: List<Long>, messageId: Long) =
        withContext(Dispatchers.IO) {
            ids.forEach { id ->
                db.attachmentDao().getById(id)?.let { db.attachmentDao().upsert(it.copy(messageId = messageId)) }
            }
        }
}

/** Room 版 [GroupProvider]：角色绑定服务优先，否则默认服务。 */
class RoomGroupProvider(private val db: AppDatabase, private val resolver: AiServiceResolver) : GroupProvider {
    override suspend fun resolveEndpoint(companionId: Long): AiEndpointConfig {
        val companion = db.companionDao().getById(companionId)
            ?: throw AiException.BadRequest("角色已不存在")
        return resolver.resolve(companion)
    }
}

/**
 * 按端点把请求分给不同的生成器：端点 baseUrl 是 `mock://` 时走假模型（只 debug），否则走真实的流式客户端。
 * 只在切到假模型时才读一次默认服务，模拟模式的开销极低。
 */
private class SwitchedGenerator(
    private val factory: (AiEndpointConfig) -> GroupGenerator,
    private val resolver: AiServiceResolver,
) : GroupGenerator {

    private var cached: Pair<AiEndpointConfig, GroupGenerator>? = null

    override suspend fun generate(turn: GroupTurn, onDelta: (String) -> Unit, onReasoning: () -> Unit): String {
        val key = turn.endpoint
        val generator = cached?.takeIf { it.first == key }?.second ?: factory(key).also { cached = key to it }
        return generator.generate(turn, onDelta, onReasoning)
    }
}
