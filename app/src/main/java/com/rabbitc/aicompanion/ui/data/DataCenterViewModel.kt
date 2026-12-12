package com.rabbitc.aicompanion.ui.data

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.backup.BackupEnvelope
import com.rabbitc.aicompanion.core.backup.BackupException
import com.rabbitc.aicompanion.core.backup.BackupManager
import com.rabbitc.aicompanion.core.backup.ImportPreview
import com.rabbitc.aicompanion.core.backup.ImportStrategy
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.ui.DbViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 数据中心业务逻辑：加密导出、导入预览与三种导入策略。 */
class DataCenterViewModel(private val db: AppDatabase) : ViewModel() {

    val companions = db.companionDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val manager get() = BackupManager(db)

    data class UiState(
        val busy: Boolean = false,
        val message: String = "",
        val isError: Boolean = false,
    )

    val ui = MutableStateFlow(UiState())

    /** 供 UI 层启动异步任务。 */
    fun launch(block: suspend () -> Unit) {
        viewModelScope.launch {
            ui.value = ui.value.copy(busy = true)
            try {
                block()
            } finally {
                ui.value = ui.value.copy(busy = false)
            }
        }
    }

    data class ImportState(
        val envelope: BackupEnvelope? = null,
        val preview: ImportPreview? = null,
    )

    val importState = MutableStateFlow(ImportState())

    suspend fun collectAndEncrypt(options: BackupManager.ExportOptions, password: String, target: Uri, context: Context): String =
        withContext(Dispatchers.IO) {
            val envelope = manager.collectEnvelope(options)
            context.contentResolver.openOutputStream(target)?.use { out ->
                val bytes = manager.writeEncrypted(envelope, password, out)
                return@withContext "导出成功：${envelope.companions.size} 个角色，${envelope.messages.size} 条消息（${bytes / 1024} KB）"
            } ?: throw BackupException("无法写入目标文件")
        }

    suspend fun readPreview(source: Uri, password: String, context: Context): ImportPreview = withContext(Dispatchers.IO) {
        val envelope = context.contentResolver.openInputStream(source)?.use { manager.readEncrypted(it, password) }
            ?: throw BackupException("无法读取文件")
        val preview = manager.preview(envelope)
        importState.value = ImportState(envelope, preview)
        preview
    }

    /**
     * 「备份到电脑」用的整包加密临时文件。
     *
     * 和本地导出共用 [BackupManager] 的信封格式，默认 [BackupManager.ExportOptions]
     * 就是全部角色、全部会话 / 消息、记忆、画像与 AI 服务配置（不含 Key）。
     */
    suspend fun exportAllToFile(password: String, context: Context): File = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "pc_backup_${System.currentTimeMillis()}.aibackup")
        file.outputStream().use { out ->
            manager.writeEncrypted(manager.collectEnvelope(BackupManager.ExportOptions()), password, out)
        }
        file
    }

    /** 「从电脑加载」：电脑发来的临时文件也走同一条解密 / 预览 / 导入链路。 */
    suspend fun readPreviewFromFile(file: File, password: String): ImportPreview = withContext(Dispatchers.IO) {
        val envelope = file.inputStream().use { manager.readEncrypted(it, password) }
        val preview = manager.preview(envelope)
        importState.value = ImportState(envelope, preview)
        preview
    }

    suspend fun runImport(strategy: ImportStrategy) {
        val envelope = importState.value.envelope ?: throw BackupException("没有待导入的备份")
        manager.import(envelope, strategy)
        importState.value = ImportState()
    }

    companion object {
        fun factory(context: Context) = DbViewModelFactory(context) { DataCenterViewModel(it) }
    }
}
