package com.rabbitc.aicompanion.core.ai

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** `/models` 与 `/user/balance` 的 URL 与响应解析。 */
class ProviderApiClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `model and balance urls collapse to provider root`() {
        assertEquals("https://api.deepseek.com/models", ProviderApiClient.modelsUrl("https://api.deepseek.com"))
        assertEquals("https://api.deepseek.com/models", ProviderApiClient.modelsUrl("https://api.deepseek.com/v1"))
        assertEquals(
            "https://proxy.example.com/v1/models",
            ProviderApiClient.modelsUrl("https://proxy.example.com/v1/chat/completions"),
        )
        assertEquals("https://api.deepseek.com/user/balance", ProviderApiClient.balanceUrl("https://api.deepseek.com/v1"))
    }

    @Test
    fun `parses model metadata`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """
                {"object":"list","data":[{
                  "id":"deepseek-flash","object":"model","owned_by":"deepseek","name":"DeepSeek-V4.1-Flash",
                  "context_window":1048576,"max_output_tokens":393216,
                  "input_modalities":["text","image"],"output_modalities":["text"],
                  "effort":{"supported_levels":["low","high","max"],"default_level":"high"},
                  "api_capabilities":{"anthropic_messages":{"system_prompt_update":"in-history","tool_update":"addition-only"}}
                }]}
                """.trimIndent(),
            ),
        )

        val models = ProviderApiClient.listModels(server.url("/v1").toString(), "sk-test")

        assertEquals(1, models.size)
        val m = models[0]
        assertEquals("deepseek-flash", m.id)
        assertEquals(1048576, m.contextWindow)
        assertEquals(393216, m.maxOutputTokens)
        assertTrue(m.supportsVision)
        assertEquals(listOf("low", "high", "max"), m.effortLevels)
        assertEquals("in-history", m.systemPromptUpdate)
        assertTrue(m.summary().contains("图片"))
    }

    @Test
    fun `standard models without name still show their id in the picker`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"object":"list","data":[{"id":"gpt-4o-mini","object":"model"},{"id":"gpt-4o","name":"GPT-4o"}]}""",
            ),
        )

        val models = ProviderApiClient.listModels(server.url("/v1").toString(), "sk-test")

        assertEquals("gpt-4o-mini", models[0].displayName)
        assertEquals("GPT-4o", models[1].displayName)
        assertTrue(models.all { it.displayName.isNotBlank() })
    }

    @Test
    fun `parses balance`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"110.00","granted_balance":"10.00","topped_up_balance":"100.00"}]}""",
            ),
        )

        val balance = ProviderApiClient.fetchBalance(server.url("/v1").toString(), "sk-test")

        assertTrue(balance.available)
        assertTrue(balance.summary().contains("¥110.00"))
        assertTrue(balance.summary().contains("赠金"))
    }

    @Test
    fun `uses explicit balance url`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"8.00"}]}""",
            ),
        )

        val balance = ProviderApiClient.fetchBalance(
            "https://example.invalid/v1",
            "sk-test",
            server.url("/v1/users/me/balance").toString(),
        )

        assertEquals("/v1/users/me/balance", server.takeRequest().path)
        assertTrue(balance.short().contains("¥8.00"))
    }

    @Test
    fun `parses kimi balance shape`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"code":123,"data":{"available_balance":49.58894,"voucher_balance":46.58893,"cash_balance":3.00001},"status":true}""",
            ),
        )

        val balance = ProviderApiClient.fetchBalance(
            server.url("/v1").toString(),
            "sk-test",
            server.url("/v1/users/me/balance").toString(),
        )

        assertTrue(balance.available)
        assertTrue(balance.summary().contains("¥49.59"))
        assertTrue(balance.summary().contains("赠金 ¥46.59"))
    }
}
