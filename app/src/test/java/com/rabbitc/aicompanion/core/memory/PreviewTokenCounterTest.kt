package com.rabbitc.aicompanion.core.memory

import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates
import com.rabbitc.aicompanion.core.summary.TokenEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 附加 Token 预览：验证摘要与军师常驻背景资料的分项统计与向后兼容。
 *
 * 边界：不传 `advisorProfile` 时结果必须和旧版逐项一致；
 * 传了军师资料时，按 `advisor_profile.tmpl` 的实际渲染文本估算，不漏算说明头。
 */
class PreviewTokenCounterTest {

    /** 空输入与旧口径一致，hasAny 为 false。 */
    @Test
    fun `empty input stays backward compatible`() {
        val breakdown = PreviewTokenCounter.count()
        assertEquals(0, breakdown.summary)
        assertEquals(0, breakdown.advisorProfile)
        assertEquals(0, breakdown.total)
        assertFalse(breakdown.hasAny)
    }

    /** 只有摘要时与旧版 count(summary) 完全一致，军师分项为 0。 */
    @Test
    fun `summary only matches legacy count`() {
        val summary = "她改叫糖果，不再叫妹妹，常去应人石站，熬夜写代码。"
        val expected = TokenEstimator.count(summary)
        val breakdown = PreviewTokenCounter.count(summary = summary)
        assertEquals(expected, breakdown.summary)
        assertEquals(0, breakdown.advisorProfile)
        assertEquals(expected, breakdown.total)
        assertTrue(breakdown.hasAny)
        // 旧的单参构造仍然可用
        assertEquals(expected, PreviewTokenCounter.Breakdown(summary = expected).total)
    }

    /** 军师资料按实际注入模板渲染后估算，说明头也被计入；空白资料不计。 */
    @Test
    fun `advisor profile follows rendered template`() {
        val profile = "97 年本科，正在面试算法岗，对方 HR 偏好稳妥表达"
        val rendered = "\n" + PromptTemplates.render("advisor_profile", mapOf("advisor_profile" to profile))
        val expected = TokenEstimator.count(rendered)
        val breakdown = PreviewTokenCounter.count(advisorProfile = "  $profile  ")
        assertEquals(expected, breakdown.advisorProfile)
        assertEquals(0, breakdown.summary)
        assertEquals(expected, breakdown.total)
        assertTrue(expected > TokenEstimator.count(profile))
        assertEquals(0, PreviewTokenCounter.count(advisorProfile = "   ").advisorProfile)
    }

    /** 摘要与军师资料同时存在时合计为两者之和。 */
    @Test
    fun `total sums both parts`() {
        val breakdown = PreviewTokenCounter.count(summary = "摘要内容", advisorProfile = "背景资料")
        assertEquals(
            breakdown.summary + breakdown.advisorProfile,
            breakdown.total,
        )
        assertTrue(breakdown.summary > 0 && breakdown.advisorProfile > 0)
    }
}
