package com.rabbitc.aicompanion.ui.chat

import com.rabbitc.aicompanion.core.tool.ToolResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 工具调用灰字的去重口径：同一工具只留一条，重试成功覆盖先前的失败。
 *
 * 用户诉求来自真实场景：地铁查线工具参数不合法先报「工具调用失败」，
 * 模型注入用法后重试成功，此时聊天里不该再留着第一次那条失败灰字。
 */
class ToolBubbleTest {

    @Test
    fun `重试成功后覆盖同工具的失败气泡`() {
        val bubbles = linkedMapOf<String, String>()
        recordToolBubble(bubbles, "navigation-service", "「导航服务」工具调用失败")
        recordToolBubble(bubbles, "navigation-service", "调用了「导航服务」插件")

        assertEquals(1, bubbles.size)
        assertEquals("调用了「导航服务」插件", bubbles["navigation-service"])
    }

    @Test
    fun `不同工具各自保留一条`() {
        val bubbles = linkedMapOf<String, String>()
        recordToolBubble(bubbles, "navigation-service", "调用了「导航服务」插件")
        recordToolBubble(bubbles, "location-weather", "调用了「位置和天气」插件")

        assertEquals(2, bubbles.size)
        assertEquals("调用了「导航服务」插件", bubbles["navigation-service"])
        assertEquals("调用了「位置和天气」插件", bubbles["location-weather"])
    }

    @Test
    fun `只有失败时保留失败气泡`() {
        val bubbles = linkedMapOf<String, String>()
        recordToolBubble(bubbles, "navigation-service", "「导航服务」工具调用失败")

        assertEquals(1, bubbles.size)
        assertEquals("「导航服务」工具调用失败", bubbles["navigation-service"])
    }

    @Test
    fun `连续失败仍只有一条且取最后一次`() {
        val bubbles = linkedMapOf<String, String>()
        recordToolBubble(bubbles, "navigation-service", "「导航服务」工具调用失败")
        recordToolBubble(bubbles, "navigation-service", "「导航服务」插件调用失败")

        assertEquals(1, bubbles.size)
        assertEquals("「导航服务」插件调用失败", bubbles["navigation-service"])
    }

    @Test
    fun `流程引导结果能读出下一步指引`() {
        val result = ToolResult(
            callId = "1", name = "rps_start", ok = false,
            content = """{"ok":false,"flow_guide":true,"guidance":"请调用 rps_play"}""",
        )
        assertEquals("请调用 rps_play", result.flowGuide())
    }

    @Test
    fun `普通失败不带流程引导`() {
        val result = ToolResult(
            callId = "2", name = "rps_play", ok = false,
            content = """{"ok":false,"error":"参数不对"}""",
        )
        assertNull(result.flowGuide())
    }
}
