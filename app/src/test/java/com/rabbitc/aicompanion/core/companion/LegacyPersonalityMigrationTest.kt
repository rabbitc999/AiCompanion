package com.rabbitc.aicompanion.core.companion

import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 补充设定迁移：内容并入文字扮演资料，好感度键清理，重跑幂等。 */
class LegacyPersonalityMigrationTest {

    private val json = Json { ignoreUnknownKeys = true }

    /** 取 JSON 字符串字段。 */
    private fun str(raw: String, key: String): String =
        runCatching { (json.parseToJsonElement(raw) as JsonObject)[key]?.jsonPrimitive?.content }.getOrNull().orEmpty()

    /** 取 JSON 字符串数组的首项，用于校验 styles 等字段没被迁移弄丢。 */
    private fun firstOfArray(raw: String, key: String): String =
        runCatching {
            ((json.parseToJsonElement(raw) as JsonObject)[key] as? kotlinx.serialization.json.JsonArray)
                ?.firstOrNull()?.jsonPrimitive?.content
        }.getOrNull().orEmpty()

    @Test
    fun `customNote merges into longDoc and affinity keys are removed`() {
        val old = """{"styles":["傲娇"],"longDoc":"人物小传","customNote":"口头禅：喵","affinity":72,"relationStability":12,"relationCooldownTarget":"BRO","relationCooldownTurns":1,"relationKind":"FRIEND"}"""
        val migrated = LegacyPersonalityMigration.migrate(old)
        assertEquals("人物小传\n口头禅：喵", str(migrated, "longDoc"))
        assertEquals("傲娇", firstOfArray(migrated, "styles"))
        assertEquals(RelationKind.FRIEND, RelationCodec.read(migrated).kind)
        for (key in listOf("customNote", "affinity", "relationStability", "relationCooldownTarget", "relationCooldownTurns")) {
            assertFalse("旧键 $key 应被清理", migrated.contains("\"$key\""))
        }
    }

    @Test
    fun `customNote works when longDoc is empty and legacy roleplay is present`() {
        val old = """{"customNote":"爱喝热牛奶","roleplay":"我们是旧识"}"""
        val migrated = LegacyPersonalityMigration.migrate(old)
        assertEquals("爱喝热牛奶\n我们是旧识", str(migrated, "longDoc"))
    }

    @Test
    fun `migration is idempotent`() {
        val old = """{"longDoc":"小传","customNote":"补充"}"""
        val once = LegacyPersonalityMigration.migrate(old)
        assertEquals(once, LegacyPersonalityMigration.migrate(once))
    }

    @Test
    fun `legacy stage maps to relation kind when kind missing`() {
        val migrated = LegacyPersonalityMigration.migrate("{}", "亲密")
        assertEquals(RelationKind.FRIEND, RelationCodec.read(migrated).kind)
    }

    @Test
    fun `malformed json returns unchanged`() {
        assertEquals("{坏掉的", LegacyPersonalityMigration.migrate("{坏掉的"))
    }
}
