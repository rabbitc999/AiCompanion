package com.rabbitc.aicompanion.core.local

import com.rabbitc.aicompanion.core.ai.AiProtocol
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelServiceBindingTest {

    private val spec = ModelCatalog.QWEN3_06

    @Test
    fun `只匹配对应模型的本机服务`() {
        assertTrue(
            LocalModelServiceBinding.isBoundProvider(
                AiProtocol.LOCAL_LLAMA, spec.fileName, spec,
            ),
        )
    }

    @Test
    fun `云端服务即使模型名相同也不动`() {
        assertFalse(
            LocalModelServiceBinding.isBoundProvider(
                AiProtocol.OPENAI_COMPATIBLE, spec.fileName, spec,
            ),
        )
    }

    @Test
    fun `另一个模型的服务不动`() {
        assertFalse(
            LocalModelServiceBinding.isBoundProvider(
                AiProtocol.LOCAL_LLAMA, ModelCatalog.QWEN3_17.fileName, spec,
            ),
        )
    }
}
