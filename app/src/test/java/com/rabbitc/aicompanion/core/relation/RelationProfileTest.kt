package com.rabbitc.aicompanion.core.relation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 关系档案的口径测试。
 *
 * 删除好感度与补充设定后，关系档案只剩**关系类型 + 性别 + 自定义称谓**：
 * - 关系类型不看性别（断言里没有任何性别条件）；
 * - 写回 personalityJson 时不能弄丢别人的字段；
 * - 锁定 / 自定义关系在 prompt 指令里的表现要钉死。
 */
class RelationProfileTest {

    // ---------------------------------------------------------------- 分类

    @Test
    fun `relation kinds carry no gender constraint`() {
        // 基友 / 闺蜜 / 死党 都不带性别前提：类型只是称谓
        for (kind in RelationKind.entries) {
            assertFalse(
                "${kind.label} 的说明里出现了性别限制",
                kind.hint.contains("男") || kind.hint.contains("女"),
            )
        }
    }

    @Test
    fun `all expected kinds exist`() {
        val labels = RelationKind.entries.map { it.label }
        for (expected in listOf("情侣", "闺蜜", "死党", "基友", "陌生人", "仇人")) {
            assertTrue("缺少关系类型 $expected", expected in labels)
        }
    }

    @Test
    fun `display label uses custom text for custom kind`() {
        val custom = RelationProfile(
            kind = RelationKind.CUSTOM,
            customLabel = "饭搭子",
        )
        assertEquals("饭搭子", custom.displayKindLabel)
        assertEquals(RelationKind.CUSTOM.label, RelationProfile(kind = RelationKind.CUSTOM).displayKindLabel)
        assertEquals("闺蜜", RelationProfile(kind = RelationKind.BESTIE, customLabel = "脏数据").displayKindLabel)
    }

    // ---------------------------------------------------------------- 序列化

    @Test
    fun `write preserves unrelated personality fields`() {
        val original = """{"styles":["温柔"],"sliders":{"黏人程度":80},"longDoc":"原始人设"}"""
        val written = RelationCodec.write(
            original,
            RelationProfile(RelationKind.BESTIE, "女", "男"),
        )
        // 别人的字段一个都不能丢
        assertTrue(written.contains("温柔"))
        assertTrue(written.contains("黏人程度"))
        assertTrue(written.contains("原始人设"))
        // 关系档案写进去了
        assertTrue(written.contains("BESTIE"))
        assertTrue(written.contains("女"))
        assertTrue(written.contains("男"))
    }

    @Test
    fun `read write round trips`() {
        val profile = RelationProfile(
            kind = RelationKind.RIVAL,
            companionGender = "女",
            userGender = "男",
        )
        val json = RelationCodec.write("{}", profile)
        val back = RelationCodec.read(json)
        assertEquals(profile, back)
    }

    @Test
    fun `custom label lives inside relationKind and is cleared on switching to preset`() {
        val json = RelationCodec.write(
            """{"relationKind":"CUSTOM:旧标签"}""",
            RelationProfile(RelationKind.FRIEND),
        )
        assertFalse("切回预设类型后不该留着自定义后缀", json.contains("CUSTOM:"))
    }

    @Test
    fun `garbage json falls back to defaults`() {
        val p = RelationCodec.read("not json at all")
        assertEquals(RelationProfile(), p)
    }

    @Test
    fun `legacy stage maps to a sensible starting point`() {
        // 老用户不该升级完就变陌生人
        assertEquals(RelationKind.LOVER, RelationCodec.legacyStageFrom("稳定").kind)
        assertEquals(RelationKind.FRIEND, RelationCodec.legacyStageFrom("亲密").kind)
        assertEquals(RelationKind.FRIEND, RelationCodec.legacyStageFrom("熟悉").kind)
        assertEquals(RelationKind.STRANGER, RelationCodec.legacyStageFrom("初识").kind)
        assertEquals(RelationKind.STRANGER, RelationCodec.legacyStageFrom("").kind)
    }

    @Test
    fun `stable prompt mentions relation kind without affinity`() {
        val text = RelationCodec.stablePartOfPrompt(RelationProfile(RelationKind.LOVER))
        assertTrue(text.contains("情侣"))
        assertFalse("好感度已删除", text.contains("好感度"))
    }

    @Test
    fun `directive instruction explains kind change with reason only`() {
        val open = RelationCodec.directiveInstruction(RelationPolicy())
        assertTrue(open.contains("relation 字段"))
        assertTrue(open.contains("\"reason\""))
        assertFalse("协议不应再出现 delta", open.contains("\"delta\""))

        val locked = RelationCodec.directiveInstruction(RelationPolicy(locked = true))
        assertTrue("锁定应禁止改关系", locked.contains("relation 一律填 null"))
        assertFalse("锁定后不该教模型改称谓", locked.contains("\"kind\""))
    }
}
