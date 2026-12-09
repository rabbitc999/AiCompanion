package com.rabbitc.aicompanion.core.soul

import org.junit.Assert.assertEquals
import org.junit.Test

class SoulStoreTest {

    @Test
    fun `same fact in two dimensions keeps the more confident one`() {
        val raw = listOf(
            SoulAnalyzer.RawInsight("沟通方式", "说话直接，倾向于用短句", confidence = 0.7),
            SoulAnalyzer.RawInsight("情绪表达", "说话直接，倾向于用短句", confidence = 0.9),
        )
        val kept = SoulStore.dropRedundantDimensions(raw)
        assertEquals(1, kept.size)
        assertEquals(0.9, kept.first().confidence, 0.0)
    }

    @Test
    fun `different facts are not merged`() {
        val raw = listOf(
            SoulAnalyzer.RawInsight("沟通方式", "说话直接"),
            SoulAnalyzer.RawInsight("兴趣主题", "最近在学吉他"),
        )
        assertEquals(2, SoulStore.dropRedundantDimensions(raw).size)
    }
}
