package com.rabbitc.aicompanion.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 失败重生成口径：只有可恢复的网络类错误值得再打一次 API，确定性错误必须立刻停。 */
class AiFailurePolicyTest {

    @Test
    fun `可恢复失败会触发重生成`() {
        assertTrue(AiFailurePolicy.retryable(AiException.Network("超时")))
        assertTrue(AiFailurePolicy.retryable(AiException.Server("500")))
        assertTrue(AiFailurePolicy.retryable(AiException.RateLimit("429")))
        assertTrue(AiFailurePolicy.retryable(AiException.Parse("坏 JSON")))
        assertTrue(AiFailurePolicy.retryable(AiException.EmptyOutput))
    }

    @Test
    fun `确定性失败不会重生成`() {
        assertFalse(AiFailurePolicy.retryable(AiException.Auth("401")))
        assertFalse(AiFailurePolicy.retryable(AiException.Balance("402")))
        assertFalse(AiFailurePolicy.retryable(AiException.BadRequest("400")))
        assertFalse(AiFailurePolicy.retryable(AiException.Cancelled))
    }

    @Test
    fun `来路不明的异常不重生成`() {
        assertFalse(AiFailurePolicy.retryable(IllegalStateException("boom")))
        assertFalse(AiFailurePolicy.retryable(RuntimeException()))
    }

    @Test
    fun `失败原因不为空且带上原文案`() {
        assertEquals("服务器繁忙（503）", AiFailurePolicy.reason(AiException.Server("服务器繁忙（503）")))
        assertEquals("boom", AiFailurePolicy.reason(IllegalStateException("boom")))
        assertEquals(
            "IllegalStateException",
            AiFailurePolicy.reason(IllegalStateException()),
        )
    }

    @Test
    fun `重生成提示词说明是请求失败并要求正常作答`() {
        val note = AiFailurePolicy.regenerateNote("服务器繁忙")
        assertTrue(note.contains("服务器繁忙"))
        assertTrue(note.contains("请求失败"))
        assertTrue(note.contains("不要道歉"))
    }

    @Test
    fun `重生成次数克制为一次`() {
        assertEquals(1, AiFailurePolicy.MAX_REGENERATE)
    }
}
