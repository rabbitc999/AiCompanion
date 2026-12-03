package com.rabbitc.aicompanion.ui.group

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.security.AndroidApiKeyVault
import java.io.File
import java.io.FileOutputStream

/**
 * 群聊离线联调的调试数据（**只在 debug 包调用**）。
 *
 * 它做的事：
 * 1. 塞一个 `mock://group` 的假服务（密钥是占位串）并设为默认——群聊会走假模型，不联网、不花额度；
 * 2. 建 3 个不同性格的测试角色 + 一个测试群；
 * 3. 顺手把当前数据库导一份到 Downloads/AICompanionBackup，方便人工造假数据（可选）。
 *
 * 目的是在没有真实 API Key 的机器上，把「编排 → 流式播字 → 落库 → 列表/气泡」整条链路跑一遍。
 */
object DebugGroupFixture {

    const val MOCK_PROVIDER_NAME = "调试·群聊假模型"

    suspend fun install(context: Context): String {
        val db = AppDatabase.get(context)
        val vault = AndroidApiKeyVault()

        // 1. 假服务（baseUrl = mock://group，Key 只是占位，永远不会发出去）
        val existing = db.aiProviderDao().getAll().firstOrNull { it.name == MOCK_PROVIDER_NAME }
        val entity = existing ?: AiProviderEntity(
            name = MOCK_PROVIDER_NAME,
            baseUrl = "mock://group",
            model = "mock",
            temperature = 0.8,
            maxOutputTokens = 200,
            streaming = true,
            apiKeyRef = vault.encrypt("mock-key"),
            isDefault = false,
        )
        val providerId = db.aiProviderDao().upsert(entity)
        db.aiProviderDao().setDefault(providerId)

        // 2. 三个测试角色（按性格标签区分语气）
        val cast = listOf(
            Triple("阿砚", """{"styles":["理性","毒舌"],"emotions":["现实主义"],"expressions":["短句"]}""", "我负责挑刺，不轻易同意别人"),
            Triple("小满", """{"styles":["温柔","撒娇"],"emotions":["共情强"],"expressions":["使用表情"]}""", "我接住大家的情绪，不跟着杠"),
            Triple("老周", """{"styles":["贫嘴","直球"],"emotions":["乐观"],"expressions":["轻松玩笑"]}""", "我只想说点好笑的，谁认真谁输"),
        )
        val ids = cast.map { (name, json, stance) ->
            val existingCompanion = db.companionDao().findByName(name).firstOrNull()
            val c = existingCompanion ?: run {
                val entity = CompanionEntity(
                    name = name,
                    personalityJson = json,
                    relationshipStage = "初识",
                    boundProviderId = providerId,
                )
                val newId = db.companionDao().upsert(entity)
                entity.copy(id = newId)
            }
            c to stance
        }

        // 3. 测试群
        val title = "调试群·周末去哪"
        val conversationId = db.conversationDao().upsert(
            ConversationEntity(
                companionId = 0,
                title = title,
                type = ConversationEntity.TYPE_GROUP,
                topic = "周末到底是宅家还是出门（用英文聊也行，模型会回中文）",
                maxRounds = 12,
            ),
        )
        db.groupMemberDao().upsertAll(
            ids.mapIndexed { index, (c, stance) ->
                GroupMemberEntity(
                    conversationId = conversationId,
                    companionId = c.id,
                    role = when (index) {
                        0 -> GroupRole.HOST
                        1 -> GroupRole.MEMBER
                        else -> GroupRole.LURKER
                    },
                    stance = stance,
                    sortOrder = index,
                )
            },
        )

        // 4. 备份一份数据库（不必须，失败也不影响上面的步骤）
        runCatching { exportDb(context) }
        return "已装好：服务「$MOCK_PROVIDER_NAME」设为默认，测试群「$title」（3 人）"
    }

    /** 把当前数据库拷进 Downloads/AICompanionBackup（Android 10+ 走 MediaStore）。 */
    private fun exportDb(context: Context) = exportDb(context, "ai_companion_backup_${System.currentTimeMillis()}.db")

    private fun exportDb(context: Context, name: String) {
        val db = AppDatabase.get(context)
        // 先 checkpoint 一次，把 WAL 里的内容并进主文件，拷出来的库才是完整的
        runCatching { db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").close() }
        val src = context.getDatabasePath("ai_companion.db")
        if (!src.exists()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AICompanionBackup")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
            context.contentResolver.openOutputStream(uri)?.use { out ->
                src.inputStream().use { it.copyTo(out) }
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "AICompanionBackup")
            dir.mkdirs()
            val dest = File(dir, name)
            FileOutputStream(dest).use { out -> src.inputStream().use { it.copyTo(out) } }
        }
    }

    /**
     * 把工程里 assets 目录打包好的种子库（`app/src/testFixtures/assets/seed.db`）放进私有目录，
     * 下次启动时 Room 打开它并自动跑迁移 —— 用来在真机/模拟器上验证「老版本数据升级」。
     * 必须在应用完全退出后调用，否则会被当前打开的连接覆盖。
     */
    fun installSeed(context: Context): String {
        // 先导出当前库做备份，万一种子库有问题还能换回来
        runCatching { exportDb(context, "ai_companion_before_seed_${System.currentTimeMillis()}.db") }
        val target = context.getDatabasePath("ai_companion.db")
        target.parentFile?.mkdirs()
        listOf(target, File(target.path + "-wal"), File(target.path + "-shm"), File(target.path + "-journal"))
            .forEach { runCatching { it.delete() } }
        context.assets.open("seed.db").use { input ->
            FileOutputStream(target).use { out -> input.copyTo(out) }
        }
        return "种子库已放入（${target.length()} 字节），杀进程后重新打开即会自动迁移"
    }

    /** 清理测试数据（不删角色，免得误删用户的）。 */
    suspend fun clear(context: Context) {
        val db = AppDatabase.get(context)
        val provider = db.aiProviderDao().getAll().firstOrNull { it.name == MOCK_PROVIDER_NAME } ?: return
        val convs = db.conversationDao().getByType(ConversationEntity.TYPE_GROUP)
            .filter { it.title.startsWith("调试群") }
        convs.forEach { c ->
            db.messageDao().deleteByConversation(c.id)
            db.groupMemberDao().removeByConversation(c.id)
            db.conversationDao().delete(c.id)
        }
        db.aiProviderDao().delete(provider.id)
    }
}
