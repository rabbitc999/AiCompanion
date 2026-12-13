package com.rabbitc.aicompanion.core.relation

import com.rabbitc.aicompanion.core.ai.AiPropertyOverride
import com.rabbitc.aicompanion.ui.provider.ProviderEditActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.6.7 三项功能的口径测试：
 * - 自定义关系（填文字 + 只锁类型，好感度照常浮动）；
 * - 角色级 AI 属性覆盖；
 * - 最大输出的 k 单位显示。
 */
class CustomRelationTest {

    // ---------- 自定义关系编解码 ----------

    @Test
    fun `custom kind encodes with prefix and decodes text`() {
        val encoded = RelationKind.encode(RelationKind.CUSTOM, "师徒")
        assertEquals("CUSTOM:师徒", encoded)
        assertEquals(RelationKind.CUSTOM, RelationKind.fromKey(encoded))
        assertEquals("师徒", RelationKind.customText(encoded))
    }

    @Test
    fun `custom label is capped at max chars`() {
        val encoded = RelationKind.encode(RelationKind.CUSTOM, "很长很长的自定义关系名称")
        assertEquals(RelationKind.CUSTOM_MAX, RelationKind.customText(encoded).length)
    }

    @Test
    fun `preset kind encodes to plain enum name`() {
        assertEquals("FRIEND", RelationKind.encode(RelationKind.FRIEND, "忽略的文字"))
        assertEquals("", RelationKind.customText("FRIEND"))
    }

    @Test
    fun `codec round trips custom label through personality json`() {
        val profile = RelationProfile(
            kind = RelationKind.CUSTOM,
            affinity = 66,
            customLabel = "笔友",
        )
        val json = RelationCodec.write("{}", profile)
        assertTrue(json.contains("CUSTOM:笔友"))
        val read = RelationCodec.read(json)
        assertEquals(RelationKind.CUSTOM, read.kind)
        assertEquals("笔友", read.customLabel)
        assertEquals("笔友", read.displayKindLabel)
    }

    @Test
    fun `legacy kind values still decode`() {
        assertEquals(RelationKind.LOVER, RelationKind.fromKey("LOVER"))
        assertEquals(RelationKind.STRANGER, RelationKind.fromKey("garbage"))
        assertEquals("陌生人", RelationKind.labelOf(null))
        assertEquals("师徒", RelationKind.labelOf("CUSTOM:师徒"))
    }

    // ---------- 自定义关系：只锁类型，好感度照常 ----------

    @Test
    fun `AI cannot change custom kind but can still move affinity`() {
        val current = RelationProfile(kind = RelationKind.CUSTOM, affinity = 50, customLabel = "师徒")
        val directive = RelationDirective(kind = RelationKind.LOVER, delta = 5, reason = "想在一起")
        val (updated, note) = RelationRules.apply(current, directive, RelationPolicy())

        assertEquals(RelationKind.CUSTOM, updated.kind)
        assertEquals("师徒", updated.customLabel)
        assertEquals(55, updated.affinity)
        assertTrue(note.contains("自定义关系"))
    }

    @Test
    fun `AI cannot turn another kind into custom`() {
        val current = RelationProfile(kind = RelationKind.FRIEND, affinity = 50)
        val directive = RelationDirective(kind = RelationKind.CUSTOM, delta = 0, reason = "换个叫法")
        val (updated, _) = RelationRules.apply(current, directive, RelationPolicy())
        assertEquals(RelationKind.FRIEND, updated.kind)
    }

    @Test
    fun `prompt kinds exclude custom so AI never tries to set it`() {
        val text = RelationCodec.directiveInstruction(
            policy = RelationPolicy(allowKindChange = true),
        )
        assertFalse("AI 的可选关系里不能有 CUSTOM", text.contains("CUSTOM"))
    }

    // ---------- 角色级 AI 属性覆盖 ----------

    @Test
    fun `override disabled follows provider entirely`() {
        val r = AiPropertyOverride.resolve(
            enabled = false,
            temperature = 0.3, thinkingMode = 2, fileParsing = 1,
            providerTemperature = 0.8, providerThinkingMode = 0, providerFileParsing = false,
        )
        assertEquals(0.8, r.temperature, 0.0001)
        assertEquals(0, r.thinkingMode)
        assertEquals(false, r.fileParsing)
    }

    @Test
    fun `override enabled applies each explicit field`() {
        val r = AiPropertyOverride.resolve(
            enabled = true,
            temperature = 0.4, thinkingMode = 2, fileParsing = 1,
            providerTemperature = 0.8, providerThinkingMode = 0, providerFileParsing = false,
        )
        assertEquals(0.4, r.temperature, 0.0001)
        assertEquals(2, r.thinkingMode)
        assertEquals(true, r.fileParsing)
    }

    @Test
    fun `minus one fields follow provider even when override enabled`() {
        val r = AiPropertyOverride.resolve(
            enabled = true,
            temperature = -1.0, thinkingMode = -1, fileParsing = -1,
            providerTemperature = 0.7, providerThinkingMode = 2, providerFileParsing = true,
        )
        assertEquals(0.7, r.temperature, 0.0001)
        assertEquals(2, r.thinkingMode)
        assertEquals(true, r.fileParsing)
    }

    @Test
    fun `override temperature is clamped to valid range`() {
        val r = AiPropertyOverride.resolve(
            enabled = true,
            temperature = 9.9, thinkingMode = 0, fileParsing = 0,
            providerTemperature = 0.8, providerThinkingMode = 0, providerFileParsing = true,
        )
        assertEquals(1.2, r.temperature, 0.0001)
    }

    // ---------- 最大输出 k 单位 ----------

    @Test
    fun `tokens under one thousand shown raw`() {
        assertEquals("256", ProviderEditActivity.format(256))
        assertEquals("1000", ProviderEditActivity.format(1000))
    }

    @Test
    fun `tokens over one thousand shown in k`() {
        assertEquals("2k", ProviderEditActivity.format(2048))
        assertEquals("1.5k", ProviderEditActivity.format(1500))
        assertEquals("400k", ProviderEditActivity.format(400000))
    }
}
