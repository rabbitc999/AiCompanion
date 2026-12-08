package com.rabbitc.aicompanion.core.backup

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
 * `.aibackup` 加密导出导入。
 *
 * 文件布局：magic(4B "AIBK") + format(1B) + salt(16B) + iv(12B) + AES-GCM 密文(JSON 信封)。
 * 密钥由用户密码经 PBKDF2-HmacSHA256（150k 迭代）派生；API Key 不包含在备份中。
 */
class BackupManager(private val db: AppDatabase, private val appVersion: String = "0.2.0") {

    data class ExportOptions(
        /** 0 = 全部角色。 */
        val companionId: Long = 0,
        val includeConversations: Boolean = true,
        /** 0 = 不限；否则只导出最近 N 天的消息与会话。 */
        val recentDays: Int = 0,
        val includeMemories: Boolean = true,
        val includeInsights: Boolean = true,
        val includeProviders: Boolean = true,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // ---------- 导出 ----------

    suspend fun collectEnvelope(options: ExportOptions): BackupEnvelope {
        val allCompanions = if (options.companionId > 0) {
            listOfNotNull(db.companionDao().getById(options.companionId))
        } else {
            db.companionDao().getAll()
        }
        val companionIds = allCompanions.map { it.id }.toSet()
        val timeFloor = if (options.recentDays > 0) System.currentTimeMillis() - options.recentDays * 86_400_000L else 0L

        val conversations = if (options.includeConversations) {
            companionIds.flatMap { db.conversationDao().getByCompanion(it) }
                .filter { it.updatedAt >= timeFloor }
        } else emptyList()
        val convIds = conversations.map { it.id }.toSet()

        val messages = if (options.includeConversations) {
            convIds.flatMap { db.messageDao().getByConversation(it) }
                .filter { it.createdAt >= timeFloor }
        } else emptyList()

        val memories = if (options.includeMemories) {
            companionIds.flatMap { db.memoryDao().getByCompanion(it) }
        } else emptyList()

        val insights = if (options.includeInsights) {
            companionIds.flatMap { db.soulInsightDao().getByCompanion(it) }
        } else emptyList()

        val history = if (options.includeInsights) {
            insights.flatMap { db.insightHistoryDao().getByInsight(it.id) }
        } else emptyList()

        val providers = if (options.includeProviders) {
            db.aiProviderDao().getAll().map {
                BackupProvider(
                    name = it.name,
                    protocol = it.protocol,
                    baseUrl = it.baseUrl,
                    model = it.model,
                    temperature = it.temperature,
                    maxOutputTokens = it.maxOutputTokens,
                    streaming = it.streaming,
                    supportsVision = it.supportsVision,
                    supportsWebSearch = it.supportsWebSearch,
                    supportsFileParsing = it.supportsFileParsing,
                    thinkingMode = it.thinkingMode,
                    isDefault = it.isDefault,
                )
            }
        } else emptyList()

        return BackupEnvelope(
            appVersion = appVersion,
            exportedAt = System.currentTimeMillis(),
            companions = allCompanions,
            conversations = conversations,
            messages = messages,
            memories = memories,
            soulInsights = insights,
            insightHistory = history,
            attachments = emptyList(),
            providers = providers,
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
                throw BackupException("不是有效的 .aibackup 文件")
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

        envelope.messages.forEach { m ->
            db.messageDao().upsert(
                m.copy(
                    id = 0,
                    conversationId = convIdMap[m.conversationId] ?: m.conversationId,
                    favorite = false,
                ),
            )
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
        db.companionDao().getAll().forEach { c ->
            db.memoryDao().deleteByCompanion(c.id)
            db.conversationDao().getByCompanion(c.id).forEach { conv ->
                db.messageDao().deleteByConversation(conv.id)
                db.conversationDao().delete(conv.id)
            }
            db.soulInsightDao().getByCompanion(c.id).forEach { insight ->
                db.insightHistoryDao().deleteByInsight(insight.id)
                db.soulInsightDao().delete(insight.id)
            }
            db.companionDao().delete(c.id)
        }
        db.aiProviderDao().getAll().forEach { db.aiProviderDao().delete(it.id) }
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
