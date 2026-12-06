package com.rabbitc.aicompanion.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 配色表的口径：id 唯一、文案不缺、脏值回落默认、每套都有自己的 overlay。
 *
 * 这几条错了界面**不会崩**，只会悄悄串色：用户选了「薄荷」，重进却回到天青；
 * 或者两套配色共用同一个 overlay，点哪张卡都一样。所以用测试盯住。
 */
class ThemeStyleTest {

    @Test
    fun idsAreUnique() {
        val ids = ThemeStyle.all().map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun labelsAndTaglinesAreFilled() {
        ThemeStyle.all().forEach { palette ->
            assertTrue("${palette.id} 缺名字", palette.label.isNotBlank())
            assertTrue("${palette.id} 缺说明", palette.tagline.isNotBlank())
        }
    }

    @Test
    fun everyPaletteHasItsOwnOverlay() {
        val overlays = ThemeStyle.all().map { it.overlay }
        assertEquals(overlays.size, overlays.toSet().size)
        overlays.forEach { assertNotEquals(0, it) }
    }

    /** 微信用量最大的场景：老版本存了不认识的 id、或者根本没存过（null）。 */
    @Test
    fun unknownIdFallsBackToDefault() {
        assertEquals(ThemeStyle.Palette.SKY, ThemeStyle.of(null))
        assertEquals(ThemeStyle.Palette.SKY, ThemeStyle.of(""))
        assertEquals(ThemeStyle.Palette.SKY, ThemeStyle.of("neon-2077"))
    }

    @Test
    fun knownIdResolves() {
        ThemeStyle.all().forEach { palette ->
            assertEquals(palette, ThemeStyle.of(palette.id))
        }
    }

    /** 选择页的顺序就是产品口径：默认 → 柔和 → 治愈 → 幻想 → 成熟。 */
    @Test
    fun defaultIsFirst() {
        assertEquals(ThemeStyle.Palette.SKY, ThemeStyle.all().first())
    }
}
