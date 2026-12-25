package com.rabbitc.aicompanion.core.companion

import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 老角色设定迁移：删除「补充设定」与好感度数值，把原有内容并进文字扮演资料。
 *
 * 为什么单独抽成纯函数：Room v19→v20 迁移和 `.bak` 备份导入都要走同一套口径，
 * 且纯函数能在 JVM 单测里钉死「补充设定不丢字」「幂等重跑不重复追加」。
 *
 * 口径：
 * - `customNote`（补充设定）与旧的 `roleplay` 键（早期扮演资料）按先后追加到 `longDoc`
 *   末尾，用换行分隔；已有的 `longDoc` 原样保留在最前面。
 * - 清掉 `affinity` / `relationStability` / `relationCooldown*` 与上面两个已并入的键。
 * - 极老角色若没有 `relationKind`，按旧 `relationshipStage` 推一个关系称谓，避免凭空变陌生人。
 * - 坏 JSON / 空串原样返回，不阻塞启动，由读取侧按默认值兜底。
 */
object LegacyPersonalityMigration {

    private val json = Json { ignoreUnknownKeys = true }

    private const val KEY_CUSTOM_NOTE = "customNote"
    private const val KEY_ROLEPLAY = "roleplay"
    private const val KEY_LONG_DOC = "longDoc"
    private const val KEY_AFFINITY = "affinity"
    private const val KEY_STABILITY = "relationStability"
    private const val KEY_COOLDOWN_TARGET = "relationCooldownTarget"
    private const val KEY_COOLDOWN_TURNS = "relationCooldownTurns"

    private val OBSOLETE_KEYS = listOf(
        KEY_CUSTOM_NOTE, KEY_ROLEPLAY, KEY_AFFINITY, KEY_STABILITY,
        KEY_COOLDOWN_TARGET, KEY_COOLDOWN_TURNS,
    )

    /**
     * 迁移一条 `personalityJson`。
     *
     * @param rawJson 角色原始人格 JSON
     * @param legacyStage 旧的 relationshipStage（仅在没有 relationKind 时用于推导关系类型）
     * @return 迁移后的人物设定 JSON；无法解析时原样返回
     */
    fun migrate(rawJson: String, legacyStage: String = ""): String {
        if (rawJson.isBlank()) return rawJson
        val obj = runCatching { json.parseToJsonElement(rawJson) as JsonObject }.getOrNull()
            ?: return rawJson
        val merged = LinkedHashMap(obj)

        /**
         * 取字符串字段。
         * @param key 键名
         */
        fun takeText(key: String): String? =
            (merged.remove(key) as? JsonPrimitive)?.content?.trim()
                ?.takeIf { it.isNotEmpty() }

        val existing = (merged[KEY_LONG_DOC] as? JsonPrimitive)?.content?.trim().orEmpty()
        val appended = listOfNotNull(
            takeText(KEY_CUSTOM_NOTE),
            takeText(KEY_ROLEPLAY),
        )
        if (appended.isNotEmpty()) {
            merged[KEY_LONG_DOC] = JsonPrimitive(
                (listOfNotNull(existing.takeIf { it.isNotEmpty() }) + appended).joinToString("\n"),
            )
        }
        OBSOLETE_KEYS.forEach { merged.remove(it) }

        if (!merged.containsKey(RelationProfile.KEY_KIND) && legacyStage.isNotBlank()) {
            merged[RelationProfile.KEY_KIND] = JsonPrimitive(
                RelationCodec.legacyStageFrom(legacyStage).kind.name,
            )
        }
        return JsonObject(merged).toString()
    }
}
