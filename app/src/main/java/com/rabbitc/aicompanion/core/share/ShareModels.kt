package com.rabbitc.aicompanion.core.share

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 分享出去的一份「角色 / 群聊设定」。
 *
 * **这里刻意不含任何消息记录，也不含 API Key：**
 * - [SharedCompanion] 里没有 `boundProviderId` —— 角色落到对方机器上用的是对方的默认服务，
 *   服务表（含加密后的 Key 引用）整个不传输；
 * - 群聊只带设定（群名 / 话题 / 世界观 / 轮数）与成员的角色设定 + 立场卡，不带 `messages`。
 *
 * 头像用 base64 内联，因为分享是「一次性的、对方要能直接看见」的东西，
 * 传一个本地路径到对面没有任何意义。
 */
@Serializable
data class SharePackage(
    /** 协议版本，将来加字段时用来拒绝不兼容的包。 */
    val version: Int = VERSION,
    /** 发送方给自己起的名字（出现在对方设备列表里）。 */
    val senderName: String = "",
    /** 发送方的分享 ID（同一个 ID 的设备列表里去重）。 */
    val senderId: String = "",
    val sentAt: Long = System.currentTimeMillis(),
    val companions: List<SharedCompanion> = emptyList(),
    val groups: List<SharedGroup> = emptyList(),
) {
    val isEmpty: Boolean get() = companions.isEmpty() && groups.isEmpty()

    /** 人类可读的摘要：「3 个角色、1 个群」。 */
    fun summary(): String {
        val parts = mutableListOf<String>()
        if (companions.isNotEmpty()) parts += "${companions.size} 个角色"
        if (groups.isNotEmpty()) parts += "${groups.size} 个群聊"
        return if (parts.isEmpty()) "空" else parts.joinToString("、")
    }

    companion object {
        const val VERSION = 1
    }
}

@Serializable
data class SharedCompanion(
    val name: String,
    /** 人格设定 JSON（原样带走）。 */
    val personalityJson: String = "{}",
    val relationshipStage: String = "初识",
    /** 头像图片的 base64（jpg/png 原始字节），没有就是空串。 */
    val avatarBase64: String = "",
    /** 头像原始扩展名，用于落盘文件名。 */
    val avatarExt: String = "jpg",
    /**
     * 角色性别（MALE / FEMALE / OTHER）。**带默认值**：旧版本发的包没这个字段，
     * 解码必须是空串而不是崩（`ignoreUnknownKeys` 管新增、默认值管缺失）。
     */
    val gender: String = "",
)

@Serializable
data class SharedGroup(
    val title: String,
    val topic: String = "",
    /** 角色扮演 / 世界观设定。 */
    val setting: String = "",
    val maxRounds: Int = ConversationEntity.DEFAULT_MAX_ROUNDS,
    val members: List<SharedMember> = emptyList(),
    /**
     * 群头像是拼合出来的低价值缓存：对方落库后自己会重拼，
     * 这里只留一个 base64 是为了「导入前预览」能直接看到它长什么样。
     */
    val avatarBase64: String = "",
)

@Serializable
data class SharedMember(
    /** 成员角色名（落库时按名字匹配：对方已有同名角色就复用，没有就新建）。 */
    val name: String,
    val personalityJson: String = "{}",
    val relationshipStage: String = "初识",
    val role: String = "member",
    /** 立场卡。 */
    val stance: String = "",
    val sortOrder: Int = 0,
    val avatarBase64: String = "",
    val avatarExt: String = "jpg",
    /** 成员性别，旧包缺省为空串。 */
    val gender: String = "",
)

/** 序列化 JSON：宽松一点，将来加字段时不至于把老包读崩。 */
object ShareCodec {

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    fun encode(pkg: SharePackage): String = json.encodeToString(SharePackage.serializer(), pkg)

    fun decode(text: String): SharePackage = json.decodeFromString(SharePackage.serializer(), text)

    /** 角色实体 → 分享结构（**丢掉 boundProviderId**，这是「不同步 Key」的落点）。 */
    fun toShared(
        companion: CompanionEntity,
        avatarBase64: String = "",
        avatarExt: String = "jpg",
    ): SharedCompanion {
        val relation = com.rabbitc.aicompanion.core.relation.RelationCodec
            .read(companion.personalityJson)
        return SharedCompanion(
            name = companion.name,
            personalityJson = companion.personalityJson,
            relationshipStage = companion.relationshipStage,
            avatarBase64 = avatarBase64,
            avatarExt = avatarExt,
            gender = relation.companionGender,
        )
    }

    /** 群 + 成员 → 分享结构。成员角色按 `companionId` 从 [companions] 里取。 */
    fun toSharedGroup(
        conversation: ConversationEntity,
        members: List<GroupMemberEntity>,
        companions: Map<Long, CompanionEntity>,
        avatarBase64: String = "",
        memberAvatars: Map<Long, Pair<String, String>> = emptyMap(),
    ): SharedGroup = SharedGroup(
        title = conversation.title,
        topic = conversation.topic,
        setting = conversation.setting,
        maxRounds = conversation.maxRounds,
        avatarBase64 = avatarBase64,
        members = members.mapNotNull { m ->
            val c = companions[m.companionId] ?: return@mapNotNull null
            val avatar = memberAvatars[m.companionId]
            SharedMember(
                name = c.name,
                personalityJson = c.personalityJson,
                relationshipStage = c.relationshipStage,
                role = m.role,
                stance = m.stance,
                sortOrder = m.sortOrder,
                avatarBase64 = avatar?.first.orEmpty(),
                avatarExt = avatar?.second ?: "jpg",
                gender = com.rabbitc.aicompanion.core.relation.RelationCodec
                    .read(c.personalityJson).companionGender,
            )
        },
    )
}
