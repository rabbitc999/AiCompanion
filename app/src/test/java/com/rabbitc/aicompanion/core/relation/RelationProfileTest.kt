package com.rabbitc.aicompanion.core.relation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 关系档案的口径测试。
 *
 * 这里钉死的是**产品判断**，不是普通功能：
 * - 数值怎么分档；
 * - 一次聊天最多涨落多少（防刷）；
 * - 关系类型不看性别（断言里没有任何性别条件）；
 * - 写回 personalityJson 时不能弄丢别人的字段。
 */
class RelationProfileTest {

    // ---------------------------------------------------------------- 分档

    @Test
    fun `tier boundaries are exact`() {
        assertEquals(AffinityTier.HOSTILE, AffinityTier.of(-100))
        assertEquals(AffinityTier.HOSTILE, AffinityTier.of(-60))
        assertEquals(AffinityTier.COLD, AffinityTier.of(-59))
        assertEquals(AffinityTier.COLD, AffinityTier.of(-1))
        assertEquals(AffinityTier.STRANGER, AffinityTier.of(0))
        assertEquals(AffinityTier.STRANGER, AffinityTier.of(19))
        assertEquals(AffinityTier.ACQUAINTED, AffinityTier.of(20))
        assertEquals(AffinityTier.CLOSE, AffinityTier.of(45))
        assertEquals(AffinityTier.INTIMATE, AffinityTier.of(70))
        assertEquals(AffinityTier.DEVOTED, AffinityTier.of(90))
        assertEquals(AffinityTier.DEVOTED, AffinityTier.of(100))
    }

    @Test
    fun `out of range values clamp to nearest tier`() {
        assertEquals(AffinityTier.HOSTILE, AffinityTier.of(-999))
        assertEquals(AffinityTier.DEVOTED, AffinityTier.of(999))
    }

    @Test
    fun `every score maps to exactly one tier`() {
        // 全区间无空洞：任意分数都能落到某个档位
        for (v in Affinity.MIN..Affinity.MAX) {
            val tier = AffinityTier.of(v)
            assertTrue("$v 落在 ${tier.label} 的区间外", v >= tier.from && v <= tier.to)
        }
    }

    // ---------------------------------------------------------------- 增减

    @Test
    fun `affinity clamps at both ends`() {
        val p = RelationProfile(affinity = 99)
        assertEquals(100, p.withAffinity(200).affinity)
        assertEquals(-100, p.withAffinity(-200).affinity)
    }

    @Test
    fun `single chat step is capped at the ai maximum`() {
        // 允许突然升温 / 急转直下，但一次最多 ±25，模型给 50 也只算 25
        assertEquals(Affinity.AI_MAX_STEP, RelationCodec.sanitizeDelta(50))
        assertEquals(-Affinity.AI_MAX_STEP, RelationCodec.sanitizeDelta(-50))
        assertEquals(3, RelationCodec.sanitizeDelta(3))
        assertEquals(0, RelationCodec.sanitizeDelta(null))
    }

    @Test
    fun `moving from hostile to devoted takes many rounds`() {
        // 200 分跨度 / 每轮最多 5 = 至少 40 轮，不能一次聊满
        var v = Affinity.MIN
        var rounds = 0
        while (v < Affinity.MAX) {
            v = Affinity.clamp(v + Affinity.MAX_STEP)
            rounds++
        }
        assertTrue("只用 $rounds 轮就能刷满，太快了", rounds >= 40)
    }

    // ---------------------------------------------------------------- 不看性别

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

    // ---------------------------------------------------------------- 序列化

    @Test
    fun `write preserves unrelated personality fields`() {
        val original = """{"styles":["温柔"],"sliders":{"黏人程度":80},"longDoc":"原始人设"}"""
        val written = RelationCodec.write(
            original,
            RelationProfile(RelationKind.BESTIE, 66, "我们是大学室友"),
        )
        // 别人的字段一个都不能丢
        assertTrue(written.contains("温柔"))
        assertTrue(written.contains("黏人程度"))
        assertTrue(written.contains("原始人设"))
        // 关系档案写进去了
        assertTrue(written.contains("BESTIE"))
        assertTrue(written.contains("66"))
        assertTrue(written.contains("我们是大学室友"))
    }

    @Test
    fun `read write round trips`() {
        val profile = RelationProfile(RelationKind.RIVAL, -20, "我们抢同一个项目的负责人")
        val json = RelationCodec.write("{}", profile)
        val back = RelationCodec.read(json)
        assertEquals(profile.kind, back.kind)
        assertEquals(profile.affinity, back.affinity)
        assertEquals(profile.roleplay, back.roleplay)
    }

    @Test
    fun `blank roleplay is removed on write`() {
        val json = RelationCodec.write(
            """{"roleplay":"旧设定"}""",
            RelationProfile(RelationKind.FRIEND, 50, ""),
        )
        assertFalse("清空扮演资料后不该还留着旧值", json.contains("旧设定"))
    }

    @Test
    fun `garbage json falls back to defaults`() {
        val p = RelationCodec.read("not json at all")
        assertEquals(RelationKind.STRANGER, p.kind)
        assertEquals(Affinity.DEFAULT, p.affinity)
    }

    @Test
    fun `legacy stage maps to a sensible starting point`() {
        // 老用户不该升级完就变陌生人
        assertEquals(RelationKind.LOVER, RelationCodec.legacyStageFrom("稳定").kind)
        assertEquals(RelationKind.FRIEND, RelationCodec.legacyStageFrom("亲密").kind)
        assertEquals(RelationKind.FRIEND, RelationCodec.legacyStageFrom("熟悉").kind)
        assertEquals(RelationKind.STRANGER, RelationCodec.legacyStageFrom("初识").kind)
        // 越深的阶段初始好感越高
        assertTrue(
            RelationCodec.legacyStageFrom("稳定").affinity >
                RelationCodec.legacyStageFrom("熟悉").affinity,
        )
    }

    // ---------------------------------------------------------------- prompt

    @Test
    fun `prompt text mentions kind and score`() {
        val text = RelationCodec.describeForPrompt(RelationProfile(RelationKind.LOVER, 88))
        assertTrue(text.contains("情侣"))
        assertTrue(text.contains("88"))
        assertTrue(text.contains("亲密"))
    }

    @Test
    fun `hostile and devoted get opposite tone hints`() {
        val hostile = RelationCodec.describeForPrompt(RelationProfile(RelationKind.RIVAL, -80))
        val devoted = RelationCodec.describeForPrompt(RelationProfile(RelationKind.LOVER, 95))
        assertTrue(hostile.contains("不耐烦"))
        assertTrue("满档降调后应是放松口径", devoted.contains("放松") || devoted.contains("敢说真话"))
    }

    @Test
    fun `roleplay is injected without truncation`() {
        val long = "设定".repeat(10_000)
        val text = RelationCodec.describeForPrompt(RelationProfile(roleplay = long))
        assertTrue(text.contains("扮演资料"))
        assertTrue("扮演资料应整段注入", text.contains(long))
        assertFalse("不应再出现截断标记", text.contains("后文省略"))
    }

    @Test
    fun `empty roleplay adds no section`() {
        val text = RelationCodec.describeForPrompt(RelationProfile())
        assertFalse(text.contains("扮演资料"))
    }

    @Test
    fun `summary reads naturally`() {
        val s = RelationProfile(RelationKind.BRO, 58).summary()
        assertEquals("死党 · 亲近 58", s)
    }
}
