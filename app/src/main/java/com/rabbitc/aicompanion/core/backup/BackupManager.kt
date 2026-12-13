package com.rabbitc.aicompanion.core.backup

import com.rabbitc.aicompanion.core.companion.CustomTraitCatalog
import com.rabbitc.aicompanion.core.data.LegacyLocalModelCleanup
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * `.bak` 加密导出导入。
 *
 * 文件布局：magic(4B "AIBK") + format(1B) + salt(16B) + iv(12B) + AES-GCM 密文(JSON 信封)。
 * 密钥由用户密码经 PBKDF2-HmacSHA256（150k 迭代）派生；API Key 不包含在备份中。
 */
class BackupManager(private val db: AppDatabase, private val appVersion: String = "0.2.0") {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // ---------- 导出 ----------

    /**
     * 全量收集：角色、会话、消息、群成员、好感度/心情历史、收藏、附件、设置、
     * 自定义性格标签全部导出；只有 AI 服务配置（含 Key 引用）刻意排除。
     * [customTraits] 由 UI 层从 SharedPreferences 读出后传入——备份层不依赖 Context。
     */
    suspend fun collectEnvelope(
        customTraits: CustomTraitCatalog = CustomTraitCatalog(),
    ): BackupEnvelope {
        val allCompanions = db.companionDao().getAll()
        val companionIds = allCompanions.map { it.id }.toSet()

        // 会话与消息固定全量导出，不受任何开关影响。
        val conversations = db.conversationDao().getAllForPreload()
        val convIds = conversations.map { it.id }.toSet()
        val messages = convIds.flatMap { db.messageDao().getByConversation(it) }

        val insights = companionIds.flatMap { db.soulInsightDao().getByCompanion(it) }

        return BackupEnvelope(
            appVersion = appVersion,
            exportedAt = System.currentTimeMillis(),
            companions = allCompanions,
            conversations = conversations,
            messages = messages,
            memories = companionIds.flatMap { db.memoryDao().getByCompanion(it) },
            soulInsights = insights,
            insightHistory = insights.flatMap { db.insightHistoryDao().getByInsight(it.id) },
            attachments = db.attachmentDao().getAll(),
            providers = emptyList(),
            groupMembers = convIds.flatMap { db.groupMemberDao().getByConversation(it) },
            relationPoints = companionIds.flatMap { db.relationPointDao().getByCompanion(it) },
            moodEvents = companionIds.flatMap { db.moodEventDao().getByCompanion(it) },
            favorites = db.favoriteDao().getAll(),
            appSettings = db.appSettingsDao().getAll(),
            customTraits = customTraits,
        )
    }

    /** 加密写出，返回写入字节数。 */
    fun writeEncrypted(envelope: BackupEnvelope, password: String, output: OutputStream): Long {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val plain = json.encodeToString(BackupEnvelope.serializer(), envelope).toByteArray(Charsets.UTF_8)
        val cipherText = cipher.doFinal(plain)

        output.use {
            it.write(MAGIC.toByteArray(Charsets.US_ASCII))
            it.write(FORMAT_VERSION)
            it.write(salt)
            it.write(iv)
            it.write(cipherText)
            it.flush()
        }
        return (4 + 1 + salt.size + iv.size + cipherText.size).toLong()
    }

    // ---------- 解析 ----------

    /** 读取并解密备份流。密码错误抛 [BackupException]。 */
    fun readEncrypted(input: InputStream, password: String): BackupEnvelope {
        input.use {
            val magic = ByteArray(4)
            if (readFully(it, magic) != 4 || magic.toString(Charsets.US_ASCII) != MAGIC) {
                throw BackupException("不是有效的 .bak 文件")
            }
            val format = it.read()
            if (format != FORMAT_VERSION) throw BackupException("不支持的备份格式版本：$format")
            val salt = ByteArray(16)
            val iv = ByteArray(12)
            if (readFully(it, salt) != 16 || readFully(it, iv) != 12) {
                throw BackupException("备份文件不完整")
            }
            val cipherText = it.readBytes()
            if (cipherText.isEmpty()) throw BackupException("备份文件不完整")
            val key = deriveKey(password, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val plain = try {
                cipher.doFinal(cipherText)
            } catch (e: Exception) {
                throw BackupException("解密失败：密码错误或文件损坏", e)
            }
            return runCatching { json.decodeFromString(BackupEnvelope.serializer(), String(plain, Charsets.UTF_8)) }
                .getOrElse { throw BackupException("备份内容解析失败：${it.message}", it) }
        }
    }

    /** 生成导入预览（数量与冲突项）。 */
    suspend fun preview(envelope: BackupEnvelope): ImportPreview {
        var conflicts = 0
        envelope.companions.forEach { c ->
            if (db.companionDao().findByName(c.name).isNotEmpty()) conflicts++
        }
        return ImportPreview(
            companions = envelope.companions.size,
            conversations = envelope.conversations.size,
            messages = envelope.messages.size,
            memories = envelope.memories.size,
            insights = envelope.soulInsights.size,
            attachmentsSizeBytes = envelope.attachments.sumOf { it.sizeBytes },
            conflicts = conflicts,
            formatVersion = envelope.formatVersion,
            appVersion = envelope.appVersion,
            exportedAt = envelope.exportedAt,
            groupMembers = envelope.groupMembers.size,
            relationPoints = envelope.relationPoints.size,
            moodEvents = envelope.moodEvents.size,
            favorites = envelope.favorites.size,
            customTraits = envelope.customTraits.traits.size,
        )
    }

    // ---------- 导入 ----------

    suspend fun import(envelope: BackupEnvelope, strategy: ImportStrategy) {
        if (strategy == ImportStrategy.OVERWRITE) {
            clearAll()
        }
        val companionIdMap = mutableMapOf<Long, Long>()
        envelope.companions.forEach { c ->
            val existing = if (strategy == ImportStrategy.MERGE) {
                db.companionDao().findByName(c.name).firstOrNull()
            } else null
            if (existing != null) {
                db.companionDao().upsert(existing.copy(personalityJson = c.personalityJson, relationshipStage = c.relationshipStage))
                companionIdMap[c.id] = existing.id
            } else {
                val newId = db.companionDao().upsert(c.copy(id = 0))
                companionIdMap[c.id] = newId
            }
        }

        val convIdMap = mutableMapOf<Long, Long>()
        envelope.conversations.forEach { conv ->
            val newConv = conv.copy(id = 0, companionId = companionIdMap[conv.companionId] ?: conv.companionId)
            val newId = db.conversationDao().upsert(newConv)
            convIdMap[conv.id] = newId
        }

        val messageIdMap = mutableMapOf<Long, Long>()
        envelope.messages.forEach { m ->
            val newId = db.messageDao().upsert(
                m.copy(
                    id = 0,
                    conversationId = convIdMap[m.conversationId] ?: m.conversationId,
                    favorite = false,
                ),
            )
            messageIdMap[m.id] = newId
        }

        // 群成员：会话 / 角色 id 都要换成导入后的新 id，否则群聊里没人说话。
        envelope.groupMembers.forEach { member ->
            db.groupMemberDao().upsert(
                member.copy(
                    id = 0,
                    conversationId = convIdMap[member.conversationId] ?: member.conversationId,
                    companionId = companionIdMap[member.companionId] ?: member.companionId,
                ),
            )
        }

        // 附件：挂在消息上，消息 id 换过就跟着换；文件本身仍在原路径。
        envelope.attachments.forEach { attachment ->
            db.attachmentDao().upsert(
                attachment.copy(id = 0, messageId = messageIdMap[attachment.messageId] ?: attachment.messageId),
            )
        }

        // 好感度曲线 / 心情事件：按角色 id 换。
        envelope.relationPoints.forEach { point ->
            db.relationPointDao().insert(
                point.copy(id = 0, companionId = companionIdMap[point.companionId] ?: point.companionId),
            )
        }
        envelope.moodEvents.forEach { event ->
            db.moodEventDao().insert(
                event.copy(id = 0, companionId = companionIdMap[event.companionId] ?: event.companionId),
            )
        }

        // 收藏是快照：消息 id 只作去重依据，换过就更新，换不到就保留 0。
        val existingFavorites = db.favoriteDao().getAll()
            .map { "${it.messageId}:${it.content}" }.toSet()
        envelope.favorites.forEach { fav ->
            val mappedMessageId = messageIdMap[fav.messageId] ?: fav.messageId
            if (strategy == ImportStrategy.MERGE &&
                "$mappedMessageId:${fav.content}" in existingFavorites
            ) return@forEach
            db.favoriteDao().insert(
                fav.copy(
                    id = 0,
                    messageId = mappedMessageId,
                    conversationId = convIdMap[fav.conversationId] ?: fav.conversationId,
                ),
            )
        }

        // 设置按 key 合并：合并策略不覆盖本机已有项（如首次进入标记、当前配色）。
        envelope.appSettings.forEach { entry ->
            if (strategy == ImportStrategy.MERGE && db.appSettingsDao().get(entry.key) != null) return@forEach
            db.appSettingsDao().put(entry)
        }

        if (strategy != ImportStrategy.MERGE || envelope.memories.isNotEmpty()) {
            val existingMemories = envelope.companions.mapNotNull { companionIdMap[it.id] }
                .flatMap { db.memoryDao().getByCompanion(it) }
                .map { "${it.companionId}:${it.content}" }.toSet()
            envelope.memories.forEach { mem ->
                val mapped = mem.copy(id = 0, companionId = companionIdMap[mem.companionId] ?: mem.companionId)
                if (strategy == ImportStrategy.MERGE && "${mapped.companionId}:${mapped.content}" in existingMemories) {
                    return@forEach
                }
                db.memoryDao().upsert(mapped)
            }
        }

        envelope.soulInsights.forEach { insight ->
            val mapped = insight.copy(id = 0, companionId = companionIdMap[insight.companionId] ?: insight.companionId)
            val newId = db.soulInsightDao().upsert(mapped)
            envelope.insightHistory.filter { it.insightId == insight.id }.forEach { h ->
                db.insightHistoryDao().insert(h.copy(id = 0, insightId = newId))
            }
        }

        val existingProviders = db.aiProviderDao().getAll()
        // 老备份里的本机模型服务不再支持：恢复时不带回来，避免导入后又是点不动的幽灵卡片。
        envelope.providers.filter { it.protocol != LegacyLocalModelCleanup.LEGACY_PROTOCOL }.forEach { p ->
            val exists = existingProviders.any { it.name == p.name && it.baseUrl == p.baseUrl }
            if (!(strategy == ImportStrategy.MERGE && exists)) {
                db.aiProviderDao().upsert(
                    com.rabbitc.aicompanion.core.data.db.AiProviderEntity(
                        name = p.name,
                        protocol = p.protocol,
                        baseUrl = p.baseUrl,
                        model = p.model,
                        temperature = p.temperature,
                        maxOutputTokens = p.maxOutputTokens,
                        streaming = p.streaming,
                        supportsVision = p.supportsVision,
                        supportsWebSearch = p.supportsWebSearch,
                        supportsFileParsing = p.supportsFileParsing,
                        thinkingMode = p.thinkingMode,
                        apiKeyRef = "",
                        isDefault = false,
                    ),
                )
            }
        }
    }

    private suspend fun clearAll() {
        // 收藏是消息快照，覆盖式导入时一起清掉，免得旧库的收藏混进新库
        db.favoriteDao().deleteAll()
        db.attachmentDao().getAll().forEach { db.attachmentDao().delete(it.id) }
        db.companionDao().getAll().forEach { c ->
            db.memoryDao().deleteByCompanion(c.id)
            db.relationPointDao().clearFor(c.id)
            db.moodEventDao().clearFor(c.id)
            db.groupMemberDao().removeByCompanion(c.id)
            db.conversationDao().getByCompanion(c.id).forEach { conv ->
                db.messageDao().deleteByConversation(conv.id)
                db.groupMemberDao().removeByConversation(conv.id)
                db.conversationDao().delete(conv.id)
            }
            db.soulInsightDao().getByCompanion(c.id).forEach { insight ->
                db.insightHistoryDao().deleteByInsight(insight.id)
                db.soulInsightDao().delete(insight.id)
            }
            db.companionDao().delete(c.id)
        }
        // 群聊会话的 companionId=0，上面按角色清不到，单独清一次。
        db.conversationDao().getAllForPreload().filter { it.isGroup }.forEach { conv ->
            db.messageDao().deleteByConversation(conv.id)
            db.groupMemberDao().removeByConversation(conv.id)
            db.conversationDao().delete(conv.id)
        }
        // AI 服务配置不进备份（Key 永不落盘），覆盖导入也不删本机配置，
        // 否则导进一份新备份后用户所有服务都没了、还得重新填 Key。
    }

    companion object {
        const val MAGIC = "AIBK"
        const val FORMAT_VERSION = 1
        private const val PBKDF2_ITERATIONS = 150_000

        private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
            return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        }

        private fun readFully(input: InputStream, buffer: ByteArray): Int {
            var read = 0
            while (read < buffer.size) {
                val n = input.read(buffer, read, buffer.size - read)
                if (n < 0) break
                read += n
            }
            return read
        }
    }
}

class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)
