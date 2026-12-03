package com.rabbitc.aicompanion.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    ],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun companionDao(): CompanionDao
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun memoryDao(): MemoryDao
    abstract fun soulInsightDao(): SoulInsightDao
    abstract fun insightHistoryDao(): InsightHistoryDao
    abstract fun attachmentDao(): AttachmentDao
    abstract fun aiProviderDao(): AiProviderDao
    abstract fun appSettingsDao(): AppSettingsDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        /** v1 -> v2：消息收藏列 + 画像历史表 + 设置表。 */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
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
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE ai_providers ADD COLUMN thinkingMode INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "ai_companion.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .build()
                    .also { instance = it }
            }
    }
}
