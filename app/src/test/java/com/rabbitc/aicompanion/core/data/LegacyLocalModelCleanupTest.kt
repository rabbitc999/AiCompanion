package com.rabbitc.aicompanion.core.data

import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LegacyLocalModelCleanupTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun provider(
        id: Long,
        protocol: String = "OPENAI_COMPATIBLE",
        isDefault: Boolean = false,
    ) = AiProviderEntity(
        id = id,
        name = "服务$id",
        protocol = protocol,
        baseUrl = "https://example.com/v1",
        model = "m",
        apiKeyRef = "",
        isDefault = isDefault,
    )

    @Test
    fun `只挑本机协议的服务`() {
        val cloud = provider(1)
        val local = provider(2, protocol = LegacyLocalModelCleanup.LEGACY_PROTOCOL)
        val sameNameCloud = provider(3).copy(name = "本机模型")

        assertEquals(listOf(2L), LegacyLocalModelCleanup.targets(listOf(cloud, local, sameNameCloud)).map { it.id })
    }

    @Test
    fun `默认服务没被删就保持原样`() {
        val providers = listOf(
            provider(1, isDefault = true),
            provider(2, protocol = LegacyLocalModelCleanup.LEGACY_PROTOCOL),
        )
        assertNull(LegacyLocalModelCleanup.nextDefault(providers, setOf(2L)))
    }

    @Test
    fun `默认服务被删就补一个剩下的`() {
        val providers = listOf(
            provider(1, protocol = LegacyLocalModelCleanup.LEGACY_PROTOCOL, isDefault = true),
            provider(2),
            provider(3),
        )
        assertEquals(2L, LegacyLocalModelCleanup.nextDefault(providers, setOf(1L)))
    }

    @Test
    fun `删光了就把默认清零`() {
        val providers = listOf(provider(1, protocol = LegacyLocalModelCleanup.LEGACY_PROTOCOL, isDefault = true))
        assertEquals(0L, LegacyLocalModelCleanup.nextDefault(providers, setOf(1L)))
    }

    @Test
    fun `目录不存在时不报删除`() {
        assertFalse(LegacyLocalModelCleanup.purgeModelFiles(temp.root))
    }

    @Test
    fun `模型目录连同残留文件一起删掉`() {
        val dir = temp.newFolder(LegacyLocalModelCleanup.MODELS_DIR)
        assertTrue(File(dir, "Qwen3-0.6B-Q4_K_M.gguf").createNewFile())
        assertTrue(File(dir, "Qwen3-1.7B-Q4_K_M.gguf.part").createNewFile())

        assertTrue(LegacyLocalModelCleanup.purgeModelFiles(temp.root))
        assertFalse(dir.exists())
    }
}
