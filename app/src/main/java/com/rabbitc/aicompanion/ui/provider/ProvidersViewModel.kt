package com.rabbitc.aicompanion.ui.provider

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.AiException
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.ai.OpenAiCompatibleClient
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.core.security.AndroidApiKeyVault
import com.rabbitc.aicompanion.ui.DbViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** AI 服务配置页业务逻辑：增删改、设默认、测试连接。 */
class ProvidersViewModel(private val db: AppDatabase) : ViewModel() {

    private val vault = AndroidApiKeyVault()
    private val client = OpenAiCompatibleClient()

    val providers = db.aiProviderDao().observeAll()

    data class TestState(val running: Boolean = false, val result: String = "", val ok: Boolean = false)
    private val _test = MutableStateFlow(TestState())
    val test: StateFlow<TestState> = _test

    /** 编辑页加载单条配置（id = 0 表示新建）。 */
    fun load(id: Long, onLoaded: (AiProviderEntity?) -> Unit) {
        if (id <= 0L) {
            onLoaded(null)
            return
        }
        viewModelScope.launch { onLoaded(db.aiProviderDao().getById(id)) }
    }

    fun save(
        existing: AiProviderEntity?,
        name: String,
        baseUrl: String,
        model: String,
        apiKey: String,
        temperature: Double,
        maxTokens: Int,
        streaming: Boolean,
        vision: Boolean,
        thinkingMode: Int,
        onDone: () -> Unit,
    ) {
        viewModelScope.launch {
            val keyRef = if (apiKey.isNotBlank()) vault.encrypt(apiKey) else existing?.apiKeyRef.orEmpty()
            // 换 Key 时清理旧密钥
            if (apiKey.isNotBlank() && existing?.apiKeyRef?.isNotBlank() == true) vault.remove(existing.apiKeyRef)
            val entity = AiProviderEntity(
                id = existing?.id ?: 0,
                name = name.trim(),
                protocol = "OPENAI_COMPATIBLE",
                baseUrl = baseUrl.trim(),
                model = model.trim(),
                temperature = temperature,
                maxOutputTokens = maxTokens,
                streaming = streaming,
                supportsVision = vision,
                thinkingMode = thinkingMode,
                apiKeyRef = keyRef,
                isDefault = existing?.isDefault ?: false,
                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            )
            val id = db.aiProviderDao().upsert(entity)
            val currentDefault = db.aiProviderDao().getDefault()
            if (currentDefault == null) db.aiProviderDao().setDefault(id)
            onDone()
        }
    }

    fun delete(provider: AiProviderEntity) {
        viewModelScope.launch {
            if (provider.apiKeyRef.isNotBlank()) vault.remove(provider.apiKeyRef)
            db.aiProviderDao().delete(provider.id)
        }
    }

    fun setDefault(id: Long) {
        viewModelScope.launch { db.aiProviderDao().setDefault(id) }
    }

    /** 测试连接：发送一条最小请求验证 Key / Base URL / 模型可用。 */
    fun testConnection(provider: AiProviderEntity) {
        viewModelScope.launch {
            _test.value = TestState(running = true)
            val key = if (provider.apiKeyRef.isNotBlank()) vault.decrypt(provider.apiKeyRef).orEmpty() else ""
            if (key.isBlank()) {
                _test.value = TestState(result = "API Key 未配置", ok = false)
                return@launch
            }
            val config = AiEndpointConfig(
                baseUrl = provider.baseUrl,
                model = provider.model,
                temperature = provider.temperature,
                maxOutputTokens = 64,
                streaming = false,
                apiKey = key,
                thinkingMode = provider.thinkingMode,
            )
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    client.completeChat(config, listOf(ChatMessage("user", "回复「连接成功」四个字")))
                }
            }
            _test.value = outcome.fold(
                onSuccess = {
                    if (it.isBlank()) {
                        TestState(
                            result = "网络连接成功，但模型未返回文字：可能是思考模式耗尽了输出上限，" +
                                "请在编辑中将「思考模式」设为关闭，或调大「最大输出」。",
                            ok = false,
                        )
                    } else {
                        TestState(result = "连接成功：${it.take(50)}", ok = true)
                    }
                },
                onFailure = {
                    val msg = (it as? AiException)?.message ?: it.message
                    TestState(result = "连接失败：$msg", ok = false)
                },
            )
        }
    }

    companion object {
        fun factory(context: Context) = DbViewModelFactory(context) { ProvidersViewModel(it) }
    }
}
