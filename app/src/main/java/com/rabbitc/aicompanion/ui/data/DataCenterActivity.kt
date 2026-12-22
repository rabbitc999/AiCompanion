package com.rabbitc.aicompanion.ui.data

import android.net.Uri
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.activity.viewModels
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.backup.ImportStrategy
import com.rabbitc.aicompanion.core.backup.PcBackupClient
import com.rabbitc.aicompanion.databinding.DialogPasswordBinding
import com.rabbitc.aicompanion.databinding.ActivityDataCenterBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 数据中心：固定全量导出为加密 `.bak`，导入前预览并选择合并 / 副本 / 覆盖三种策略。
 */
class DataCenterActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDataCenterBinding

    private val vm: DataCenterViewModel by viewModels { DataCenterViewModel.factory(this) }

    /** 电脑备份地址记住上次用的，换 Wi-Fi 后只改 IP 即可。 */
    private val pcPrefs by lazy { getSharedPreferences("local_ui", MODE_PRIVATE) }

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        vm.launch {
            try {
                val message = vm.collectAndEncrypt(
                    binding.passwordInput.text.toString(),
                    uri,
                )
                // 成功只弹一次 Toast，不占页面上方的提示位；失败仍留给红色错误行。
                Toast.makeText(this@DataCenterActivity, message, Toast.LENGTH_LONG).show()
                vm.ui.value = DataCenterViewModel.UiState()
            } catch (e: Exception) {
                vm.ui.value = DataCenterViewModel.UiState(message = "导出失败：${e.message}", isError = true)
            }
        }
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) askPassword(uri)
    }

    /** 解密预览页只回传策略；信封仍在 DataCenterViewModel 里，导入继续由数据中心执行。 */
    private val previewLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            resetImport()
            return@registerForActivityResult
        }
        val strategy = runCatching {
            ImportStrategy.valueOf(result.data?.getStringExtra(BackupPreviewActivity.EXTRA_STRATEGY).orEmpty())
        }.getOrNull()
        if (strategy == null) {
            resetImport()
            vm.ui.value = DataCenterViewModel.UiState(message = "导入策略无效，已取消", isError = true)
        } else {
            runImport(strategy)
        }
    }

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityDataCenterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }

        binding.btnExport.setOnClickListener { launchExport() }
        binding.btnChooseFile.setOnClickListener { importLauncher.launch(arrayOf("*/*")) }
        binding.passwordInput.doAfterTextChanged {
            binding.btnExport.isEnabled = (it?.length ?: 0) >= 6
        }

        val savedHost = pcPrefs.getString(KEY_PC_HOST, "").orEmpty()
        if (isLocalOnlyHost(savedHost)) {
            // 早期测试留下的 127.0.0.1 不是电脑地址，别让它一直回填。
            pcPrefs.edit().remove(KEY_PC_HOST).apply()
        } else {
            binding.pcHostInput.setText(savedHost)
        }
        binding.pcPortInput.setText(
            pcPrefs.getInt(KEY_PC_PORT, PcBackupClient.DEFAULT_PORT).toString(),
        )
        binding.btnBackupToPc.setOnClickListener { backupToPc() }
        binding.btnLoadFromPc.setOnClickListener { loadFromPc() }

        observe()
    }

    /**
     * 订阅 LiveData/StateFlow 的变化以刷新界面。
     */
    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.ui.collect { state ->
                        binding.busyBar.isVisible = state.busy
                        binding.btnExport.isEnabled = !state.busy && binding.passwordInput.text.length >= 6
                        // 状态提示统一用 Toast，不再占页面顶部的位置；弹完就清空，避免重放
                        if (state.message.isNotEmpty()) {
                            Toast.makeText(
                                this@DataCenterActivity,
                                state.message,
                                if (state.isError) Toast.LENGTH_LONG else Toast.LENGTH_SHORT,
                            ).show()
                            vm.ui.value = state.copy(message = "")
                        }
                    }
                }
            }
        }
    }

    // ---------- 导出 ----------

    /**
     * 启动导出。
     */
    private fun launchExport() {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        exportLauncher.launch("aicompanion_$stamp.bak")
    }

    // ---------- 电脑备份 ----------

    /**
     * pc目标相关处理。
     * @return Pair<String, Int>? 类型结果
     */
    private fun pcTarget(): Pair<String, Int>? {
        val host = binding.pcHostInput.text?.toString()?.trim().orEmpty()
        val port = binding.pcPortInput.text?.toString()?.trim()?.toIntOrNull()
        if (host.isBlank()) {
            toast("先填电脑 IP")
            return null
        }
        if (isLocalOnlyHost(host)) {
            toast("127.0.0.1 是手机自己，请填电脑的局域网 IP")
            return null
        }
        if (port == null || port !in 1..65535) {
            toast("端口不对")
            return null
        }
        pcPrefs.edit().putString(KEY_PC_HOST, host).putInt(KEY_PC_PORT, port).apply()
        return host to port
    }

    /**
     * 备份到电脑：直接生成一份「全部角色 + 全部会话 / 消息」的加密临时包，
     * 再走 TCP 发给电脑。密码只用于本地加密，不进入网络协议。
     */
    private fun backupToPc() {
        val target = pcTarget() ?: return
        val password = binding.pcPasswordInput.text.toString()
        if (password.length < 6) {
            toast("先填电脑备份密码（至少 6 位）")
            return
        }
        val (host, port) = target
        vm.launch {
            var temp: File? = null
            try {
                vm.ui.value = vm.ui.value.copy(message = "正在生成全部数据备份…", isError = false)
                val file = vm.exportAllToFile(password)
                temp = file
                vm.ui.value = vm.ui.value.copy(message = "正在发送到电脑…", isError = false)
                val result = withContext(Dispatchers.IO) {
                    PcBackupClient.upload(host, port, file)
                }
                if (!result.ok) {
                    vm.ui.value = DataCenterViewModel.UiState(message = result.message, isError = true)
                    return@launch
                }
                Toast.makeText(
                    this@DataCenterActivity,
                    "已备份到电脑：${result.fileName}",
                    Toast.LENGTH_LONG,
                ).show()
                vm.ui.value = DataCenterViewModel.UiState()
            } catch (e: Exception) {
                vm.ui.value = DataCenterViewModel.UiState(
                    message = "备份到电脑失败：${e.message}",
                    isError = true,
                )
            } finally {
                temp?.delete()
            }
        }
    }

    /** 从电脑加载：下载最新一份，再复用本地导入的密码解密 / 预览 / 策略选择。 */
    private fun loadFromPc() {
        val (host, port) = pcTarget() ?: return
        vm.launch {
            var temp: File? = null
            try {
                vm.ui.value = vm.ui.value.copy(message = "正在从电脑加载…", isError = false)
                val destination = File(cacheDir, "pc_load_${System.currentTimeMillis()}.bak")
                temp = destination
                val result = withContext(Dispatchers.IO) {
                    PcBackupClient.download(host, port, destination)
                }
                if (!result.ok) {
                    vm.ui.value = DataCenterViewModel.UiState(message = result.message, isError = true)
                    return@launch
                }
                val file = result.file ?: destination
                temp = null // 文件交给密码弹窗，取消 / 解密成功时由它清理
                vm.ui.value = DataCenterViewModel.UiState()
                Toast.makeText(
                    this@DataCenterActivity,
                    "已从电脑加载：${result.fileName}",
                    Toast.LENGTH_LONG,
                ).show()
                askPasswordForFile(file)
            } catch (e: Exception) {
                vm.ui.value = DataCenterViewModel.UiState(
                    message = "从电脑加载失败：${e.message}",
                    isError = true,
                )
            } finally {
                temp?.delete()
            }
        }
    }

    /**
     * 弹出密码输入框，校验后继续导入。
     *
     * @param file file
     */
    private fun askPasswordForFile(file: File) {
        val d = DialogPasswordBinding.inflate(layoutInflater)
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("输入备份密码")
            .setView(d.root)
            .setPositiveButton("解密预览") { _, _ ->
                val password = d.passwordInput.text.toString()
                vm.launch {
                    try {
                        val preview = vm.readPreviewFromFile(file, password)
                        file.delete()
                        previewLauncher.launch(BackupPreviewActivity.intent(this@DataCenterActivity, preview))
                    } catch (e: Exception) {
                        file.delete()
                        resetImport()
                        vm.ui.value = DataCenterViewModel.UiState(
                            message = "读取失败：${e.message}",
                            isError = true,
                        )
                    }
                }
            }
            .setNegativeButton("取消") { _, _ -> file.delete() }
            .setOnCancelListener { file.delete() }
            .show()
    }

    /** 回环 / 通配地址只指向手机自己或“所有网卡”，不能作为电脑目标。 */
    private fun isLocalOnlyHost(host: String): Boolean {
        val value = host.trim().lowercase()
        return value == "localhost" || value == "::1" || value == "[::1]" ||
            value == "0.0.0.0" || value.startsWith("127.")
    }

    /**
     * toast相关处理。
     *
     * @param text 文本内容
     */
    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    // ---------- 导入 ----------

    /**
     * 弹出密码输入框，校验后继续导入备份。
     *
     * @param uri 资源 URI
     */
    private fun askPassword(uri: Uri) {
        val d = DialogPasswordBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("输入备份密码")
            .setView(d.root)
            .setPositiveButton("解密预览") { _, _ ->
                val password = d.passwordInput.text.toString()
                vm.launch {
                    try {
                        val preview = vm.readPreview(uri, password, this)
                        previewLauncher.launch(BackupPreviewActivity.intent(this@DataCenterActivity, preview))
                    } catch (e: Exception) {
                        resetImport()
                        vm.ui.value = DataCenterViewModel.UiState(message = "读取失败：${e.message}", isError = true)
                    }
                }
            }
            .setNegativeButton("取消", null)
            .create()
        dialog.show()
    }

    /**
     * run导入相关处理。
     *
     * @param strategy strategy
     */
    private fun runImport(strategy: ImportStrategy) {
        val label = when (strategy) {
            ImportStrategy.MERGE -> "合并数据"
            ImportStrategy.COPY -> "新建副本"
            ImportStrategy.OVERWRITE -> "覆盖全部"
        }
        vm.launch {
            try {
                vm.runImport(strategy)
                Toast.makeText(this@DataCenterActivity, "导入完成（$label）", Toast.LENGTH_LONG).show()
                vm.ui.value = DataCenterViewModel.UiState()
            } catch (e: Exception) {
                vm.ui.value = DataCenterViewModel.UiState(message = "导入失败：${e.message}", isError = true)
            }
        }
    }

    /**
     * 重置导入。
     */
    private fun resetImport() {
        vm.importState.value = DataCenterViewModel.ImportState()
    }

    /**
     * 页面或视图销毁时释放资源、解绑监听。
     * 防止监听器持有引用造成泄漏。
     */
    override fun onDestroy() {
        super.onDestroy()
    }

    companion object {
        private const val KEY_PC_HOST = "pc_backup_host"
        private const val KEY_PC_PORT = "pc_backup_port"

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @return Intent 类型结果
         */
        fun intent(context: Context): Intent = Intent(context, DataCenterActivity::class.java)
    }
}
