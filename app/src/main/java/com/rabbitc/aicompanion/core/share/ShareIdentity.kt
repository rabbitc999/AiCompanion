package com.rabbitc.aicompanion.core.share

import android.content.Context
import androidx.core.content.edit
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import java.io.File
import java.util.Base64
import java.util.UUID

/**
 * 本机的「分享身份」：一个给自己起的名字 + 一个稳定的分享 ID。
 *
 * 名字会出现在**对方设备的列表里**（所以允许重名、允许随时改）；
 * ID 用来在同名设备里区分谁是谁，也用来在列表里把自己过滤掉（同一台机不能跟自己同步）。
 */
class ShareIdentity(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 设备名：用户没改过就用机型，改过就一直用改过的。 */
    var displayName: String
        get() = prefs.getString(KEY_NAME, null)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_NAME
        set(value) = prefs.edit { putString(KEY_NAME, value.trim().take(MAX_NAME)) }

    /** 分享 ID：第一次用到时生成，之后固定。 */
    val shareId: String
        get() = prefs.getString(KEY_ID, null) ?: UUID.randomUUID().toString().take(12).also {
            prefs.edit { putString(KEY_ID, it) }
        }

    companion object {
        private const val PREFS = "share_identity"
        private const val KEY_NAME = "display_name"
        private const val KEY_ID = "share_id"
        const val MAX_NAME = 20

        /** 默认名：机型可能很长，截一下。 */
        val DEFAULT_NAME: String = (android.os.Build.MODEL ?: "我的设备").take(MAX_NAME)
    }
}

/**
 * 头像的 base64 编解码。
 *
 * 甲方面板要「对方列表里就能看到头像」，而本地路径传过去没意义，所以内联。
 * 但没有下限也不行：一张 5MB 的原图 base64 之后要 6.7MB，一个群四个人就爆了——
 * 所以统一压到 [MAX_AVATAR_BYTES] 以内再传，超了就传空（对方会用默认头像）。
 */
object ShareAvatars {

    /** 单张头像上限 256KB：头像最终只显示 36dp，256KB 已经绰绰有余。 */
    const val MAX_AVATAR_BYTES = 256 * 1024

    /** 读本地文件 → base64（失败或超限返回空串）。 */
    fun encodeFile(path: String?): Pair<String, String> {
        if (path.isNullOrBlank()) return "" to "jpg"
        val file = File(path)
        if (!file.exists() || file.length() > MAX_AVATAR_BYTES) return "" to "jpg"
        return runCatching {
            Base64.getEncoder().encodeToString(file.readBytes()) to
                (file.extension.ifBlank { "jpg" })
        }.getOrDefault("" to "jpg")
    }

    /** base64 → 落盘的字节；空串或超限返回 null。 */
    fun decodeBytes(base64: String): ByteArray? {
        if (base64.isBlank()) return null
        return runCatching { Base64.getDecoder().decode(base64) }
            .getOrNull()
            ?.takeIf { it.size in 1..MAX_AVATAR_BYTES }
    }
}

/**
 * 把「本机选了哪些角色 / 群」打包成 [SharePackage]。
 *
 * 走数据库读当前设定，**不碰 messages 表**——这是「不同步消息记录」的落点。
 */
object SharePacker {

    suspend fun pack(
        db: AppDatabase,
        identity: ShareIdentity,
        companionIds: List<Long>,
        groupIds: List<Long>,
    ): SharePackage {
        val companions = mutableListOf<SharedCompanion>()
        for (id in companionIds) {
            val c = db.companionDao().getById(id) ?: continue
            val (b64, ext) = ShareAvatars.encodeFile(c.avatarUri)
            companions += ShareCodec.toShared(c, b64, ext)
        }

        val groups = mutableListOf<SharedGroup>()
        for (id in groupIds) {
            val conv = db.conversationDao().getById(id) ?: continue
            if (!conv.isGroup) continue
            val memberRows = db.groupMemberDao().getByConversation(id)
            val memberMap = memberRows.mapNotNull { m ->
                db.companionDao().getById(m.companionId)?.let { m.companionId to it }
            }.toMap()
            val memberAvatars = memberRows.associate { m ->
                val c = memberMap[m.companionId]
                m.companionId to ShareAvatars.encodeFile(c?.avatarUri)
            }
            val (groupB64, _) = ShareAvatars.encodeFile(conv.avatarPath)
            groups += ShareCodec.toSharedGroup(conv, memberRows, memberMap, groupB64, memberAvatars)
        }

        return SharePackage(
            senderName = identity.displayName,
            senderId = identity.shareId,
            companions = companions,
            groups = groups,
        )
    }

    /** 收集所有可分享的条目（给分享页列表用）：角色 + 群聊。 */
    suspend fun collectChoices(db: AppDatabase): Choices {
        val companions = db.companionDao().getAll()
        val groups = db.conversationDao().getByType(ConversationEntity.TYPE_GROUP)
        return Choices(companions = companions, groups = groups)
    }

    data class Choices(
        val companions: List<CompanionEntity> = emptyList(),
        val groups: List<ConversationEntity> = emptyList(),
    )
}
