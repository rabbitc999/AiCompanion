package com.rabbitc.aicompanion.ui.group

import android.content.Context
import com.rabbitc.aicompanion.BuildConfig
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.security.AndroidApiKeyVault
import com.rabbitc.aicompanion.core.group.GroupPromptAssembler

/**
 * 群聊内容验收用的调试数据（**只在 debug 包里生效**，release 里第一次判断就直接返回失败）。
 *
 * 验收需要真实模型：装 3 个性格互相冲突的测试角色 + 一个测试群，服务设置成 DeepSeek 官方端点。
 * Key 用 AndroidKeyStore 加密后落库，和正常在「AI 服务」页填的一模一样；本函数不接受 Key 参数，
 * 由调用方（debug 命令 `am broadcast`）从 intent 里取，**不写日志、不回显**。
 */
object DebugContentAcceptance {

    const val PROVIDER_NAME = "验收·DeepSeek"

    private val CAST = listOf(
        Triple(
            "阿砚",
            """{"styles":["理性","毒舌"],"emotions":["现实主义"],"expressions":["短句","直白表达"]}""",
            "我负责挑刺：任何方案先问一句「凭什么」，不轻易同意别人",
        ),
        Triple(
            "小满",
            """{"styles":["温柔","撒娇"],"emotions":["共情强"],"expressions":["使用表情","口语化"]}""",
            "我接住大家的情绪，不跟着杠；但别人说丧气话我会劝他再想想",
        ),
        Triple(
            "老周",
            """{"styles":["贫嘴","直球"],"emotions":["乐观"],"expressions":["轻松玩笑"]}""",
            "我只负责搞笑和抬杠：谁说得太正经我就把他逗笑，谁认真谁输",
        ),
    )

    /** 没有 Key 时只装角色和群；有 Key 时额外配好 DeepSeek 服务。 */
    suspend fun install(context: Context, apiKey: String = "", topic: String = DEFAULT_TOPIC): String {
        if (!BuildConfig.DEBUG) return "仅 debug 包可用"
        val db = AppDatabase.get(context)
        val providerId = if (apiKey.isNotBlank()) {
            val vault = AndroidApiKeyVault()
            val existing = db.aiProviderDao().getAll().firstOrNull { it.name == PROVIDER_NAME }
            val entity = AiProviderEntity(
                id = existing?.id ?: 0,
                name = PROVIDER_NAME,
                baseUrl = "https://api.deepseek.com",
                model = "deepseek-chat",
                temperature = 1.0,
                maxOutputTokens = 2048,
                streaming = true,
                apiKeyRef = vault.encrypt(apiKey),
                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            )
            val id = db.aiProviderDao().upsert(entity)
            db.aiProviderDao().setDefault(id)
            id
        } else 0L

        val members = CAST.map { (name, json, stance) ->
            val existing = db.companionDao().findByName(name).firstOrNull()
            // 复用的角色也要把「绑定服务」改成本次验收用的那个，否则它还会走旧库里的假服务
            val c = if (existing != null) {
                if (providerId > 0L && existing.boundProviderId != providerId) {
                    existing.copy(boundProviderId = providerId, updatedAt = System.currentTimeMillis())
                        .also { db.companionDao().upsert(it) }
                } else {
                    existing
                }
            } else {
                val e = CompanionEntity(
                    name = name,
                    personalityJson = json,
                    relationshipStage = "初识",
                    boundProviderId = providerId,
                )
                e.copy(id = db.companionDao().upsert(e))
            }
            c to stance
        }

        val title = "验收群·周末怎么过"
        val conversationId = db.conversationDao().upsert(
            ConversationEntity(
                companionId = 0,
                title = title,
                type = ConversationEntity.TYPE_GROUP,
                topic = topic,
                maxRounds = ConversationEntity.MAX_ROUNDS_LIMIT,
            ),
        )
        db.groupMemberDao().upsertAll(
            members.mapIndexed { index, (c, stance) ->
                GroupMemberEntity(
                    conversationId = conversationId,
                    companionId = c.id,
                    // 三个人都是常驻：真实群里「潜水」只适合挂名的人，
                    // 全员常驻才看得出三方立场互相拉扯（实测 lurker 永远等不到 @）
                    role = if (index == 0) GroupRole.HOST else GroupRole.MEMBER,
                    // 立场卡是打散「互相客气」的唯一手段，这里给三条互相冲突的
                    stance = GroupPromptAssembler.stanceOrDefault(stance, c.personalityJson),
                    sortOrder = index,
                )
            },
        )
        return "已装好验收群「$title」（${members.size} 人）" +
            if (providerId > 0L) "，服务「$PROVIDER_NAME」已设为默认" else "（未配置 Key）"
    }

    const val DEFAULT_TOPIC = "这周末到底是宅家、出门玩，还是加班干活？谁先说谁输"
}
