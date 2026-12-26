package com.rabbitc.aicompanion.core.summary

import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.ui.companion.PersonalityDraft
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 角色专属「压缩时开启思考」：只认 personalityJson，不读全局 app_settings。 */
class ChatSummarySettingsTest {

    @Test
    fun `defaults to off for legacy or broken personality json`() {
        assertFalse(ChatSummarySettings.thinkingOf("{}"))
        assertFalse(ChatSummarySettings.thinkingOf("""{"mbti":"INTJ","longDoc":"设定"}"""))
        assertFalse(ChatSummarySettings.thinkingOf("not json"))
        assertFalse(ChatSummarySettings.thinkingOf("""{"summaryThinking":"true"}"""))
        assertEquals(1, ChatSummarySettings.thinkingMode(ChatSummarySettings.DEFAULT_THINKING))
        assertEquals(2, ChatSummarySettings.thinkingMode(true))
    }

    @Test
    fun `draft roundtrip keeps per-character thinking flag and relation fields`() {
        val draft = PersonalityDraft(mbti = "INTJ", longDoc = "小满", summaryThinking = true)
        val payload = Json.encodeToString(PersonalityDraft.serializer(), draft)
        val json = RelationCodec.write(
            payload,
            RelationProfile(kind = com.rabbitc.aicompanion.core.relation.RelationKind.LOVER),
        )
        assertTrue(ChatSummarySettings.thinkingOf(json))
        val obj = Json.parseToJsonElement(json) as JsonObject
        assertEquals("INTJ", (obj["mbti"] as? JsonPrimitive)?.content)
        assertEquals(
            com.rabbitc.aicompanion.core.relation.RelationKind.LOVER,
            RelationCodec.read(json).kind,
        )
    }
}
