package com.rabbitc.aicompanion.core.backup

import com.rabbitc.aicompanion.core.companion.CustomTrait
import com.rabbitc.aicompanion.core.companion.CustomTraitCatalog
import com.rabbitc.aicompanion.core.companion.CustomTraitCategory
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.data.db.RelationPointEntity
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 备份信封 v2：新增功能的数据必须能完整往返，旧格式仍能读。 */
class BackupEnvelopeTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `v2 envelope round trips new feature tables`() {
        val envelope = BackupEnvelope(
            appVersion = "1.7.0",
            exportedAt = 123L,
            groupMembers = listOf(GroupMemberEntity(id = 1, conversationId = 2, companionId = 3)),
            relationPoints = listOf(RelationPointEntity(id = 4, companionId = 3, value = 60, delta = 5)),
            moodEvents = listOf(MoodEventEntity(id = 5, companionId = 3, v = 0.4, a = 0.5, tension = 0.2)),
            customTraits = CustomTraitCatalog(
                listOf(CustomTrait("uuid", CustomTraitCategory.STYLE, "佛系", "不争不抢", "随便都行")),
            ),
        )
        val decoded = json.decodeFromString(
            BackupEnvelope.serializer(),
            json.encodeToString(BackupEnvelope.serializer(), envelope),
        )
        assertEquals(2, decoded.formatVersion)
        assertEquals(envelope.groupMembers, decoded.groupMembers)
        assertEquals(envelope.relationPoints, decoded.relationPoints)
        assertEquals(envelope.moodEvents, decoded.moodEvents)
        assertEquals("佛系", decoded.customTraits.traits.single().label)
    }

    @Test
    fun `old format backup is still readable`() {
        val old = """
            {"formatVersion":1,"appVersion":"1.6.0","exportedAt":1,
             "companions":[],"conversations":[],"messages":[],
             "providers":[]}
        """.trimIndent()
        val decoded = json.decodeFromString(BackupEnvelope.serializer(), old)
        assertEquals(1, decoded.formatVersion)
        assertTrue(decoded.groupMembers.isEmpty())
        assertTrue(decoded.moodEvents.isEmpty())
        assertTrue(decoded.customTraits.traits.isEmpty())
    }

    @Test
    fun `import preview carries new counts`() {
        val preview = ImportPreview(
            companions = 1, conversations = 2, messages = 3, memories = 0, insights = 0,
            attachmentsSizeBytes = 0, conflicts = 0, formatVersion = 2,
            appVersion = "1.7.0", exportedAt = 1,
            groupMembers = 4, relationPoints = 5, moodEvents = 6, favorites = 7, customTraits = 8,
        )
        val decoded = json.decodeFromString(
            ImportPreview.serializer(),
            json.encodeToString(ImportPreview.serializer(), preview),
        )
        assertEquals(4, decoded.groupMembers)
        assertEquals(8, decoded.customTraits)
    }
}
