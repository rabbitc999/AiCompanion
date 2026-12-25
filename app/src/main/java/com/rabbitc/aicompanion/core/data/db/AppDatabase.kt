package com.rabbitc.aicompanion.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 应用数据库：单实例，集中登记全部实体与版本迁移。
 *
 * 用应用上下文构建，进程内只保留一份；实体清单与 [get] 里注册的迁移一一对应，
 * 任一端改动都要同步，否则启动时 Room 的 schema 校验会失败。
 */
@Database(
    entities = [
        CompanionEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        MemoryEntity::class,
        SoulInsightEntity::class,
        InsightHistoryEntity::class,
        AttachmentEntity::class,
        AiProviderEntity::class,
        AppSettingsEntity::class,
        MoodEventEntity::class,
        FavoriteEntity::class,
        com.rabbitc.aicompanion.core.plugin.PluginSettingEntity::class,
        com.rabbitc.aicompanion.core.plugin.PluginStateEntity::class,
    ],
    version = 20,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    /** 获取角色 DAO。 */
    abstract fun companionDao(): CompanionDao

    /**
     * 获取情绪事件 DAO。
     * @return MoodEventDao
     */
    abstract fun moodEventDao(): MoodEventDao
    /**
     * 获取会话 DAO。
     * @return ConversationDao
     */
    abstract fun conversationDao(): ConversationDao
    /**
     * 获取消息 DAO。
     * @return MessageDao
     */
    abstract fun messageDao(): MessageDao
    /**
     * 获取收藏 DAO。
     * @return FavoriteDao
     */
    abstract fun favoriteDao(): FavoriteDao
    /**
     * 获取记忆 DAO。
     * @return MemoryDao
     */
    abstract fun memoryDao(): MemoryDao
    /**
     * 获取画像 DAO。
     * @return SoulInsightDao
     */
    abstract fun soulInsightDao(): SoulInsightDao
    /**
     * 获取画像历史 DAO。
     * @return InsightHistoryDao
     */
    abstract fun insightHistoryDao(): InsightHistoryDao
    /**
     * 获取附件 DAO。
     * @return AttachmentDao
     */
    abstract fun attachmentDao(): AttachmentDao
    /**
     * 获取 AI 服务 DAO。
     * @return AiProviderDao
     */
    abstract fun aiProviderDao(): AiProviderDao
    /**
     * 获取设置 DAO。
     * @return AppSettingsDao
     */
    abstract fun appSettingsDao(): AppSettingsDao
    /**
     * 获取插件设置 DAO。
     * @return com.rabbitc.aicompanion.core.plugin.PluginSettingDao
     */
    abstract fun pluginSettingDao(): com.rabbitc.aicompanion.core.plugin.PluginSettingDao
    /**
     * 获取插件状态 DAO。
     * @return com.rabbitc.aicompanion.core.plugin.PluginStateDao
     */
    abstract fun pluginStateDao(): com.rabbitc.aicompanion.core.plugin.PluginStateDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        /** v1 -> v2：消息收藏列 + 画像历史表 + 设置表。 */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS insight_history (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "insightId INTEGER NOT NULL, version INTEGER NOT NULL, description TEXT NOT NULL, " +
                        "confidence REAL NOT NULL, updatedAt INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_insight_history_insightId ON insight_history(insightId)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS app_settings (`key` TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(`key`))",
                )
            }
        }

        /** v2 -> v3：AI 服务新增思考模式开关。 */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE ai_providers ADD COLUMN thinkingMode INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v3 -> v4：AI 群聊。
         *
         * 全部是 `ALTER TABLE ADD COLUMN` 带默认值 + 新建 `group_members` 表，
         * 老数据落到 `type='single'` / `senderId=0` / `turnIndex=0`，单聊行为完全不变。
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN type TEXT NOT NULL DEFAULT 'single'")
                db.execSQL("ALTER TABLE conversations ADD COLUMN topic TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN maxRounds INTEGER NOT NULL DEFAULT 12")
                db.execSQL("ALTER TABLE conversations ADD COLUMN avatarPath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN summaryCursor INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN senderId INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN senderName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN mentions TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN turnIndex INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS group_members (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "conversationId INTEGER NOT NULL, " +
                        "companionId INTEGER NOT NULL, " +
                        "role TEXT NOT NULL DEFAULT 'member', " +
                        "stance TEXT NOT NULL DEFAULT '', " +
                        "sortOrder INTEGER NOT NULL DEFAULT 0, " +
                        "joinedAt INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_group_members_conversationId " +
                        "ON group_members (conversationId)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_group_members_companionId " +
                        "ON group_members (companionId)",
                )
            }
        }

        /**
         * 4 → 5：给群聊加「群设定 / 角色扮演提示词」。
         *
         * 只有一列，带默认值，老群聊（[ConversationEntity.setting] 为 ""）行为完全不变。
         */
        /**
     * 5 -> 6：好感度曲线。只加一张表，老数据一行不动。
     *
     * 索引名必须和 Room 自动生成的一致（`index_<表>_<列>`），否则 schema 校验会在启动时崩。
     */
    private val MIGRATION_5_6 = object : Migration(5, 6) {
        /**
         * 执行数据库迁移。
         * @param db db
         */
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `relation_history` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `companionId` INTEGER NOT NULL,
                    `at` INTEGER NOT NULL,
                    `value` INTEGER NOT NULL,
                    `delta` INTEGER NOT NULL,
                    `note` TEXT NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_relation_history_companionId` " +
                    "ON `relation_history` (`companionId`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_relation_history_at` " +
                    "ON `relation_history` (`at`)",
            )
        }
    }

    /**
         * 6 -> 7：情绪事件表。纯 append，老数据没有情绪就当没有发生过，行为不变。
         * 索引名必须和 Room 生成的一致（`index_<表>_<列>`）。
         */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mood_events` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `companionId` INTEGER NOT NULL,
                        `at` INTEGER NOT NULL,
                        `v` REAL NOT NULL,
                        `a` REAL NOT NULL,
                        `tension` REAL NOT NULL,
                        `why` TEXT NOT NULL,
                        `cause` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `durationMin` INTEGER NOT NULL,
                        `sootheCount` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mood_events_companionId` " +
                        "ON `mood_events` (`companionId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mood_events_at` " +
                        "ON `mood_events` (`at`)",
                )
            }
        }

    /**
     * 7 -> 8：消息页置顶 + 未读角标。
     *
     * 单聊挂在 companions（列表一行是一个角色，不是一个会话），群聊挂在 conversations。
     * 全部带默认值，老数据保持不置顶、无未读。
     */
    private val MIGRATION_7_8 = object : Migration(7, 8) {
        /**
         * 执行数据库迁移。
         * @param db db
         */
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `companions` ADD COLUMN `pinned` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `companions` ADD COLUMN `unreadCount` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `conversations` ADD COLUMN `pinned` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `conversations` ADD COLUMN `unreadCount` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `companions` ADD COLUMN `hidden` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `conversations` ADD COLUMN `hidden` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * 8 -> 9：AI 服务新增「联网搜索 / 模型文件解析」能力标记，附件记录服务商 file_id。
     *
     * 两个能力都默认 0：老配置升级后仍然走本地解析、不联网，行为不变。
     * `remoteFileId` 只有开启模型文件解析并上传成功后才有值。
     */
    private val MIGRATION_8_9 = object : Migration(8, 9) {
        /**
         * 执行数据库迁移。
         * @param db db
         */
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `supportsWebSearch` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `supportsFileParsing` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `attachments` ADD COLUMN `remoteFileId` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `relationDelta` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * 9 -> 10：消息新增情绪变化提示。
     *
     * 默认空串，老消息不会凭空多出一行「情绪」。
     */
    private val MIGRATION_9_10 = object : Migration(9, 10) {
        /**
         * 执行数据库迁移。
         * @param db db
         */
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `moodHint` TEXT NOT NULL DEFAULT ''")
        }
    }

    /**
     * 10 -> 11：通话文字记录。纯新增表，老数据一行不动。
     * 索引名必须和 Room 自动生成的一致，否则启动时会做 schema 校验失败。
     */
    private val MIGRATION_10_11 = object : Migration(10, 11) {
        /**
         * 执行数据库迁移。
         * @param db db
         */
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `call_sessions` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `companionId` INTEGER NOT NULL,
                    `startedAt` INTEGER NOT NULL,
                    `endedAt` INTEGER NOT NULL,
                    `turns` INTEGER NOT NULL,
                    `photoCount` INTEGER NOT NULL,
                    `transcript` TEXT NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_call_sessions_companionId` " +
                    "ON `call_sessions` (`companionId`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_call_sessions_startedAt` " +
                    "ON `call_sessions` (`startedAt`)",
            )
        }
    }

    private val MIGRATION_4_5 = object : Migration(4, 5) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN setting TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * 11 -> 12：删除语音通话功能。
         *
         * 通话记录表整张丢弃；聊天里遗留的 `[[CALL:id]]` 系统卡片一起删掉——
         * 解析它的 `CallCards` 已经移除，留着只会在气泡里露出一串裸标记。
         * 这些都是客户端生成的卡片，不含用户输入，删掉不丢内容。
         */
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `call_sessions`")
                db.execSQL("DELETE FROM `messages` WHERE `content` LIKE '[[CALL:%'")
            }
        }

        /**
         * 12 -> 13：引用消息 + 收藏夹。
         *
         * 消息只加四个带默认值的快照列（老消息 quoteId=0，界面不会多出引用块）；
         * 收藏夹是一张独立的快照表，消息被删 / 聊天记录被清都不影响已经收藏的内容。
         * 索引名必须和 Room 生成的一致（`index_<表>_<列>`），否则启动时 schema 校验失败。
         */
        private val MIGRATION_12_13 = object : Migration(12, 13) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `quoteId` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `quoteSender` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `quoteTime` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `quoteContent` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `favorites` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`messageId` INTEGER NOT NULL, " +
                        "`conversationId` INTEGER NOT NULL, " +
                        "`role` TEXT NOT NULL, " +
                        "`senderName` TEXT NOT NULL, " +
                        "`content` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`savedAt` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_favorites_savedAt` ON `favorites` (`savedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_favorites_messageId` ON `favorites` (`messageId`)")
            }
        }

        /** v13 -> v14：插件系统。只建两张新表，不动任何老数据。 */
        private val MIGRATION_13_14 = object : Migration(13, 14) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `plugin_settings` (" +
                        "`pluginId` TEXT NOT NULL, " +
                        "`key` TEXT NOT NULL, " +
                        "`value` TEXT NOT NULL, " +
                        "`type` TEXT NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`pluginId`, `key`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `plugin_state` (" +
                        "`pluginId` TEXT NOT NULL PRIMARY KEY, " +
                        "`enabled` INTEGER NOT NULL, " +
                        "`version` TEXT NOT NULL, " +
                        "`failedCount` INTEGER NOT NULL, " +
                        "`installedAt` INTEGER NOT NULL)",
                )
            }
        }

        /**
         * v14 -> v15：记忆新增「取代 / 被取代」两个标记。
         *
         * 默认 0，老记忆保持有效；只有之后被新记忆语义冲突覆盖的才会置位。
         * 只加两列，老数据一行不动。
         */
        private val MIGRATION_14_15 = object : Migration(14, 15) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `memories` ADD COLUMN `supersedesId` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `memories` ADD COLUMN `supersededBy` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v15 -> v16：历史连发拆分。
         *
         * schema 没有任何变化，纯粹把老版本「几段话挤在一条气泡」的 AI 回复拆成多条。
         * 这是唯一一次切分历史消息的时机——只在数据库真正从旧版本升上来时执行；
         * 迁移完成后冷启动不再扫描，也没有 bool 标记要判断。
         * 拆过的消息不再含空行，重跑天然幂等。
         */
        private val MIGRATION_15_16 = object : Migration(15, 16) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                com.rabbitc.aicompanion.core.data.AssistantBubbleMigrator.migrate(db)
            }
        }

        /**
         * v16 -> v17：头像预设从矢量图换成 PNG 插画。
         *
         * schema 不变，纯数据迁移：把角色表里指向已删除矢量头像的 `avatarUri` 按性别
         * 随机重映射到 5 张新 PNG（男 m1/m2、女 f1/f2、中性 bunny）；用户自己上传的
         * 图片原样保留。迁移只在这一刻跑一次，拆出的逻辑见 [AvatarMigrator]。
         */
        private val MIGRATION_16_17 = object : Migration(16, 17) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                com.rabbitc.aicompanion.core.data.AvatarMigrator.migrate(db)
            }
        }

        /**
         * v17 -> v18：角色级 AI 属性覆盖。四列都带「跟随服务」的默认值，
         * 老角色升级后 [CompanionEntity.aiOverrideEnabled] 为 false，行为完全不变。
         * 温度用 -1 表示跟随（Double 列不适合 nullable + 默认），思考 / 文件解析同理。
         */
        private val MIGRATION_17_18 = object : Migration(17, 18) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `companions` ADD COLUMN `aiOverrideEnabled` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `companions` ADD COLUMN `aiTemperature` REAL NOT NULL DEFAULT -1.0")
                db.execSQL("ALTER TABLE `companions` ADD COLUMN `aiThinkingMode` INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE `companions` ADD COLUMN `aiFileParsingOverride` INTEGER NOT NULL DEFAULT -1")
            }
        }

        /**
         * v18 -> v19：彻底删除群聊。
         *
         * 直接 DROP `group_members`，再把 conversations / messages 两张共享表重建为
         * 只含单聊字段的新表：旧的群聊会话（type='group'）和它们的消息一并丢弃，
         * 单聊数据按列一一搬过来，companionId / id 都不变，角色与聊天记录不丢。
         *
         * SQLite 的 DROP COLUMN 在低版本不可用，所以用「建新表 -> 拷数据 -> 删旧表 -> 改名」
         * 这一套；索引名必须和 Room 生成的一致，否则启动时的 schema 校验会失败。
         */
        private val MIGRATION_18_19 = object : Migration(18, 19) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `group_members`")

                // 群聊会话及其消息：群已删除，这些数据没有单聊语义，整体丢弃
                db.execSQL("DELETE FROM `messages` WHERE `conversationId` IN (SELECT `id` FROM `conversations` WHERE `type` = 'group' OR `companionId` = 0)")
                db.execSQL("DELETE FROM `conversations` WHERE `type` = 'group' OR `companionId` = 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `conversations_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `companionId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `summaryCursor` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "INSERT INTO `conversations_new` (`id`, `companionId`, `title`, `summary`, " +
                        "`createdAt`, `updatedAt`, `summaryCursor`) " +
                        "SELECT `id`, `companionId`, `title`, `summary`, " +
                        "`createdAt`, `updatedAt`, `summaryCursor` FROM `conversations`",
                )
                db.execSQL("DROP TABLE `conversations`")
                db.execSQL("ALTER TABLE `conversations_new` RENAME TO `conversations`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_conversations_companionId` " +
                        "ON `conversations` (`companionId`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `messages_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `conversationId` INTEGER NOT NULL,
                        `role` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `attachmentIds` TEXT NOT NULL,
                        `analyzed` INTEGER NOT NULL,
                        `favorite` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `senderName` TEXT NOT NULL,
                        `relationDelta` INTEGER NOT NULL,
                        `moodHint` TEXT NOT NULL,
                        `quoteId` INTEGER NOT NULL,
                        `quoteSender` TEXT NOT NULL,
                        `quoteTime` INTEGER NOT NULL,
                        `quoteContent` TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "INSERT INTO `messages_new` (`id`, `conversationId`, `role`, `content`, " +
                        "`attachmentIds`, `analyzed`, `favorite`, `createdAt`, `senderName`, " +
                        "`relationDelta`, `moodHint`, `quoteId`, `quoteSender`, `quoteTime`, `quoteContent`) " +
                        "SELECT `id`, `conversationId`, `role`, `content`, `attachmentIds`, `analyzed`, " +
                        "`favorite`, `createdAt`, `senderName`, `relationDelta`, `moodHint`, " +
                        "`quoteId`, `quoteSender`, `quoteTime`, `quoteContent` FROM `messages`",
                )
                db.execSQL("DROP TABLE `messages`")
                db.execSQL("ALTER TABLE `messages_new` RENAME TO `messages`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_conversationId` ON `messages` (`conversationId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_createdAt` ON `messages` (`createdAt`)")

                // 群聊自动推进的开关与遗留设置：功能已删除，配置一并清掉
                db.execSQL("DELETE FROM `app_settings` WHERE `key` LIKE 'group\\_proactive\\_%' ESCAPE '\\'")
            }
        }

        /**
         * v19 -> v20：删除补充设定与好感度系统。
         *
         * - 逐条迁移角色人格 JSON：原有 `customNote`（和更早的 `roleplay`）并进 `longDoc`
         *   文字扮演资料，清掉好感度 / 稳定度 / 冷静期键，极老角色按旧阶段补关系类型；
         *   口径集中在 [LegacyPersonalityMigration]，备份导入复用同一函数。
         * - 重建 `companions` 去掉 `relationshipStage`、重建 `messages` 去掉 `relationDelta`，
         *   再丢掉 `relation_history` 表与两处遗留设置开关。
         * 索引名必须和 Room 生成的一致，否则启动时 schema 校验失败。
         */
        private val MIGRATION_19_20 = object : Migration(19, 20) {
            /**
             * 执行数据库迁移。
             * @param db db
             */
            override fun migrate(db: SupportSQLiteDatabase) {
                // ---- 角色表：迁移人格 JSON + 去掉关系阶段列 ----
                val cursor = db.query("SELECT id, name, avatarUri, personalityJson, relationshipStage, boundProviderId, createdAt, updatedAt, pinned, unreadCount, hidden, aiOverrideEnabled, aiTemperature, aiThinkingMode, aiFileParsingOverride FROM companions")
                val rows = ArrayList<Array<Any?>>()
                cursor.use { c ->
                    while (c.moveToNext()) {
                        rows += arrayOf(
                            c.getLong(0), c.getString(1), c.getString(2),
                            com.rabbitc.aicompanion.core.companion.LegacyPersonalityMigration.migrate(
                                c.getString(3), c.getString(4),
                            ),
                            c.getLong(5), c.getLong(6), c.getLong(7), c.getInt(8),
                            c.getInt(9), c.getInt(10), c.getInt(11), c.getDouble(12),
                            c.getInt(13), c.getInt(14),
                        )
                    }
                }
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `companions_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `avatarUri` TEXT,
                        `personalityJson` TEXT NOT NULL,
                        `boundProviderId` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `pinned` INTEGER NOT NULL,
                        `unreadCount` INTEGER NOT NULL,
                        `hidden` INTEGER NOT NULL,
                        `aiOverrideEnabled` INTEGER NOT NULL,
                        `aiTemperature` REAL NOT NULL,
                        `aiThinkingMode` INTEGER NOT NULL,
                        `aiFileParsingOverride` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                rows.forEach { row ->
                    db.execSQL(
                        "INSERT INTO `companions_new` (`id`, `name`, `avatarUri`, `personalityJson`, " +
                            "`boundProviderId`, `createdAt`, `updatedAt`, `pinned`, `unreadCount`, `hidden`, " +
                            "`aiOverrideEnabled`, `aiTemperature`, `aiThinkingMode`, `aiFileParsingOverride`) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        row,
                    )
                }
                db.execSQL("DROP TABLE `companions`")
                db.execSQL("ALTER TABLE `companions_new` RENAME TO `companions`")

                // ---- 消息表：去掉好感度增量列 ----
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `messages_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `conversationId` INTEGER NOT NULL,
                        `role` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `attachmentIds` TEXT NOT NULL,
                        `analyzed` INTEGER NOT NULL,
                        `favorite` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `senderName` TEXT NOT NULL,
                        `moodHint` TEXT NOT NULL,
                        `quoteId` INTEGER NOT NULL,
                        `quoteSender` TEXT NOT NULL,
                        `quoteTime` INTEGER NOT NULL,
                        `quoteContent` TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "INSERT INTO `messages_new` (`id`, `conversationId`, `role`, `content`, " +
                        "`attachmentIds`, `analyzed`, `favorite`, `createdAt`, `senderName`, " +
                        "`moodHint`, `quoteId`, `quoteSender`, `quoteTime`, `quoteContent`) " +
                        "SELECT `id`, `conversationId`, `role`, `content`, `attachmentIds`, `analyzed`, " +
                        "`favorite`, `createdAt`, `senderName`, `moodHint`, `quoteId`, `quoteSender`, " +
                        "`quoteTime`, `quoteContent` FROM `messages`",
                )
                db.execSQL("DROP TABLE `messages`")
                db.execSQL("ALTER TABLE `messages_new` RENAME TO `messages`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_conversationId` ON `messages` (`conversationId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_createdAt` ON `messages` (`createdAt`)")

                // ---- 好感度曲线与遗留开关 ----
                db.execSQL("DROP TABLE IF EXISTS `relation_history`")
                db.execSQL(
                    "DELETE FROM `app_settings` WHERE `key` IN " +
                        "('chat_hide_affinity_hints', 'relation_manual_change_warning_hidden')",
                )
            }
        }

        /**
         * 读取键值。
         * @param context 上下文
         */
        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "ai_companion.db",
                )
                    .addMigrations(
                        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                        MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
                        MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12,
                        MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16,
                        MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20,
                    )
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .build()
                    .also { instance = it }
            }
    }
}
