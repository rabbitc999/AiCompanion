package com.rabbitc.aicompanion.core.plugin

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.serialization.Serializable

/**
 * 插件设置项。
 *
 * 主键 (pluginId, key) 天然隔离插件命名空间。`value` 对普通类型是字符串化结果，
 * 对 `secret` 类型是 `ApiKeyVault` 的 `ks:` 引用（明文永不落库）。
 * `type` 冗余 manifest 声明，读回时不必再解析 manifest。
 */
@Serializable
@Entity(tableName = "plugin_settings", primaryKeys = ["pluginId", "key"])
data class PluginSettingEntity(
    val pluginId: String,
    val key: String,
    val value: String,
    val type: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** 插件运行时状态：开关、已装版本、连续失败数。 */
@Serializable
@Entity(tableName = "plugin_state")
data class PluginStateEntity(
    @PrimaryKey val pluginId: String,
    val enabled: Boolean = false,
    val version: String = "",
    val failedCount: Int = 0,
    val installedAt: Long = System.currentTimeMillis(),
)

@Dao
interface PluginSettingDao {
    @Query("SELECT * FROM plugin_settings WHERE pluginId = :pluginId")
    suspend fun allFor(pluginId: String): List<PluginSettingEntity>

    @Query("SELECT * FROM plugin_settings WHERE pluginId = :pluginId AND `key` = :key")
    suspend fun get(pluginId: String, key: String): PluginSettingEntity?

    @Upsert
    suspend fun put(entry: PluginSettingEntity)

    @Query("DELETE FROM plugin_settings WHERE pluginId = :pluginId")
    suspend fun deleteAllFor(pluginId: String)
}

@Dao
interface PluginStateDao {
    @Query("SELECT * FROM plugin_state")
    suspend fun all(): List<PluginStateEntity>

    @Query("SELECT * FROM plugin_state WHERE pluginId = :pluginId")
    suspend fun get(pluginId: String): PluginStateEntity?

    @Upsert
    suspend fun put(entry: PluginStateEntity)

    @Query("DELETE FROM plugin_state WHERE pluginId = :pluginId")
    suspend fun delete(pluginId: String)
}
