package com.rabbitc.aicompanion.ui.local

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.ai.AiProtocol
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.local.LocalModelServiceBinding
import com.rabbitc.aicompanion.core.local.LocalModelSpec
import com.rabbitc.aicompanion.core.local.LocalModels
import com.rabbitc.aicompanion.core.local.ModelCatalog
import com.rabbitc.aicompanion.core.local.ModelDownloader
import com.rabbitc.aicompanion.core.local.ModelStore
import com.rabbitc.aicompanion.core.local.humanSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 本机模型下载页的状态机。
 *
 * 同一时间只跑一个下载：模型动辄几百 MB，两个并发既抢带宽也让进度条互相打断，
 * 不如点了第二个就提示「等当前这个下完」。
 */
class LocalModelViewModel(app: Application) : AndroidViewModel(app) {

    enum class State { IDLE, DOWNLOADING, VERIFYING, READY, ERROR }

    data class Row(
        val spec: LocalModelSpec,
        val state: State = State.IDLE,
        val message: String = "",
        val bytes: Long = 0L,
        val speedBps: Long = 0L,
    ) {
        val fraction: Float
            get() = if (spec.sizeBytes <= 0L) 0f else (bytes.toFloat() / spec.sizeBytes).coerceIn(0f, 1f)
    }

    private val modelsDir = LocalModels.dir()
    private val store = ModelStore(modelsDir)
    private val downloader = ModelDownloader(modelsDir)

    private val _rows = MutableStateFlow(initialRows())
    val rows: StateFlow<List<Row>> = _rows

    val totalBytes: Long get() = store.totalBytes()

    private var job: Job? = null

    init {
        // 升级/重装后模型还在、但服务表可能是空的：进来就补登记，避免「下过了却用不了」
        viewModelScope.launch {
            ModelCatalog.all.filter { store.isReady(it) }.forEach { registerProvider(it) }
        }
    }

    private fun initialRows(): List<Row> = ModelCatalog.all.map { spec ->
        when {
            store.isReady(spec) -> Row(spec, State.READY, "已下载，可直接使用", spec.sizeBytes)
            store.downloadedBytes(spec) > 0L ->
                Row(spec, State.IDLE, "已暂停，已下载 ${humanSize(store.downloadedBytes(spec))}")
            else -> Row(spec, State.IDLE, "未下载")
        }
    }

    fun download(spec: LocalModelSpec) {
        if (job?.isActive == true) {
            update(spec) { it.copy(state = State.ERROR, message = "已有下载在进行，等它下完再点这个") }
            return
        }
        job = viewModelScope.launch {
            update(spec) { it.copy(state = State.DOWNLOADING, message = "正在连接…", speedBps = 0) }
            try {
                downloader.download(spec) { p ->
                    update(spec) { row ->
                        when (p.stage) {
                            ModelDownloader.Stage.DOWNLOADING -> row.copy(
                                state = State.DOWNLOADING,
                                bytes = p.bytes,
                                speedBps = p.speedBps,
                                message = "${humanSize(p.bytes)} / ${humanSize(p.total)}",
                            )
                            ModelDownloader.Stage.VERIFYING -> row.copy(
                                state = State.VERIFYING,
                                bytes = p.bytes,
                                speedBps = 0,
                                message = "校验中…",
                            )
                        }
                    }
                }
                update(spec) {
                    it.copy(
                        state = State.READY,
                        message = "已下载，可直接使用",
                        bytes = spec.sizeBytes,
                        speedBps = 0,
                    )
                }
                registerProvider(spec)
            } catch (e: CancellationException) {
                val done = store.downloadedBytes(spec)
                update(spec) {
                    it.copy(
                        state = State.IDLE,
                        speedBps = 0,
                        message = if (done > 0) "已暂停，已下载 ${humanSize(done)}" else "已取消",
                    )
                }
                throw e
            } catch (e: Exception) {
                update(spec) {
                    it.copy(state = State.ERROR, speedBps = 0, message = e.message ?: "下载失败")
                }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }

    fun delete(spec: LocalModelSpec) {
        if (job?.isActive == true) cancel()
        store.delete(spec)
        viewModelScope.launch {
            val removed = runCatching {
                LocalModelServiceBinding.unregister(AppDatabase.get(getApplication()), spec)
            }.getOrElse { false }
            update(spec) {
                it.copy(
                    state = State.IDLE,
                    bytes = 0L,
                    speedBps = 0L,
                    message = if (removed) "已删除模型和对应 AI 服务" else "模型已删除",
                )
            }
        }
    }

    /**
     * 下载完成后自动在「AI 服务」里登记一条本机服务。
     *
     * 这样用户不用去服务页手写 baseUrl/模型名——本机模型本来就是一条普通服务，
     * 登记完就能在角色里绑定、能被设为默认、能被测试连接，全部复用既有逻辑。
     * 已经有同名本机服务就跳过，不重复插入。
     */
    private suspend fun registerProvider(spec: LocalModelSpec) {
        runCatching {
            val dao = AppDatabase.get(getApplication()).aiProviderDao()
            val existing = dao.getAll().firstOrNull {
                it.protocol == AiProtocol.LOCAL_LLAMA && it.model == spec.fileName
            }
            if (existing != null) return

            val id = dao.upsert(
                AiProviderEntity(
                    name = spec.displayName,
                    protocol = AiProtocol.LOCAL_LLAMA,
                    baseUrl = "",
                    model = spec.fileName,
                    temperature = 0.8,
                    maxOutputTokens = 512,
                    streaming = true,
                    supportsVision = false,
                    thinkingMode = 1,
                    apiKeyRef = "",
                ),
            )
            if (dao.getDefault() == null) dao.setDefault(id)
        }
    }

    private fun update(spec: LocalModelSpec, block: (Row) -> Row) {
        _rows.value = _rows.value.map { if (it.spec.id == spec.id) block(it) else it }
    }

    override fun onCleared() {
        super.onCleared()
        job?.cancel()
    }
}
