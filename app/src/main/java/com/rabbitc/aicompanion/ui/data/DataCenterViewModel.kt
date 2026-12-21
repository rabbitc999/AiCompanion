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
import com.rabbitc.aicompanion.core.companion.CustomTraitCatalog
import com.rabbitc.aicompanion.core.companion.CustomTraitsStore
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.ui.DbViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 数据中心业务逻辑：加密导出、导入预览与三种导入策略。 */
class DataCenterViewModel(private val db: AppDatabase, private val context: Context) : ViewModel() {

    private val manager get() = BackupManager(db)

    /**
     * UiState 类。
     */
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

    /**
     * ImportState 类。
     */
    data class ImportState(
        val envelope: BackupEnvelope? = null,
        val preview: ImportPreview? = null,
    )

    val importState = MutableStateFlow(ImportState())

    /**
     * collectAndEncrypt相关处理。
     *
     * @param password password
     * @param target 目标
     * @return String 类型结果
     */
    suspend fun collectAndEncrypt(password: String, target: Uri): String =
        withContext(Dispatchers.IO) {
            val traits = CustomTraitsStore.load(context)
            val envelope = manager.collectEnvelope(traits)
            context.contentResolver.openOutputStream(target)?.use { out ->
                val bytes = manager.writeEncrypted(envelope, password, out)
                return@withContext "导出成功：${envelope.companions.size} 个角色，${envelope.messages.size} 条消息（${bytes / 1024} KB）"
            } ?: throw BackupException("无法写入目标文件")
        }

    /**
     * 读取预览。
     *
     * @param source source
     * @param password password
     * @param context 上下文
     * @return ImportPreview 类型结果
     */
    suspend fun readPreview(source: Uri, password: String, context: Context): ImportPreview = withContext(Dispatchers.IO) {
        val envelope = context.contentResolver.openInputStream(source)?.use { manager.readEncrypted(it, password) }
            ?: throw BackupException("无法读取文件")
        val preview = manager.preview(envelope)
        importState.value = ImportState(envelope, preview)
        preview
    }

    /** 「备份到电脑」用的整包加密临时文件，内容和本地导出完全一致（全量、不含 AI 配置）。 */
    suspend fun exportAllToFile(password: String): File = withContext(Dispatchers.IO) {
        // 电脑端服务按 .bak 后缀识别备份，内部临时文件与手动导出保持一致。
        val file = File(context.cacheDir, "pc_backup_${System.currentTimeMillis()}.bak")
        val traits = CustomTraitsStore.load(context)
        file.outputStream().use { out ->
            manager.writeEncrypted(manager.collectEnvelope(traits), password, out)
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

    /**
     * run导入相关处理。
     *
     * @param strategy strategy
     */
    suspend fun runImport(strategy: ImportStrategy) {
        val envelope = importState.value.envelope ?: throw BackupException("没有待导入的备份")
        manager.import(envelope, strategy)
        // 自定义性格标签目录存在 SharedPreferences，导入层拿不到 Context，由这里补上。
        if (envelope.customTraits.traits.isNotEmpty()) {
            val merged = if (strategy == ImportStrategy.MERGE) {
                val local = CustomTraitsStore.load(context).traits
                val localLabels = local.map { it.label }.toSet()
                CustomTraitCatalog(
                    local + envelope.customTraits.traits.filterNot { it.label in localLabels },
                )
            } else envelope.customTraits
            CustomTraitsStore.save(context, merged)
        }
        importState.value = ImportState()
    }

    companion object {
        /**
         * 构造 ViewModelProvider.Factory。
         * 统一封装依赖注入入口。
         *
         * @param context 上下文
         */
        fun factory(context: Context) = DbViewModelFactory(context) {
            DataCenterViewModel(it, context.applicationContext)
        }
    }
}
