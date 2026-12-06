package com.rabbitc.aicompanion.ui.data

import android.net.Uri
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.backup.BackupManager
import com.rabbitc.aicompanion.core.backup.ImportPreview
import com.rabbitc.aicompanion.core.backup.ImportStrategy
import com.rabbitc.aicompanion.databinding.DialogPasswordBinding
import com.rabbitc.aicompanion.databinding.ActivityDataCenterBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 数据中心：全部 / 部分导出为加密 `.aibackup`，导入前预览并选择合并 / 副本 / 覆盖三种策略。
 */
class DataCenterActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDataCenterBinding

    private val vm: DataCenterViewModel by viewModels { DataCenterViewModel.factory(this) }

    private var selectedCompanionId = 0L
    private var recentDays = 0

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        vm.launch {
            try {
                val message = vm.collectAndEncrypt(
                    BackupManager.ExportOptions(
                        companionId = selectedCompanionId,
                        includeConversations = binding.checkConversations.isChecked,
                        favoritesOnly = binding.checkFavoritesOnly.isChecked,
                        recentDays = recentDays,
                        includeMemories = binding.checkMemories.isChecked,
                        includeInsights = binding.checkInsights.isChecked,
                        includeProviders = binding.checkProviders.isChecked,
                    ),
                    binding.passwordInput.text.toString(),
                    uri,
                    this,
                )
                vm.ui.value = DataCenterViewModel.UiState(message = message)
            } catch (e: Exception) {
                vm.ui.value = DataCenterViewModel.UiState(message = "导出失败：${e.message}", isError = true)
            }
        }
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) askPassword(uri)
    }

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

        buildRangeChips()
        binding.btnExport.setOnClickListener { launchExport() }
        binding.btnChooseFile.setOnClickListener { importLauncher.launch(arrayOf("*/*")) }
        binding.passwordInput.doAfterTextChanged {
            binding.btnExport.isEnabled = (it?.length ?: 0) >= 6
        }

        observe()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.companions.collect { renderScopeChips(it.map { c -> c.id to c.name }) } }
                launch {
                    vm.ui.collect {
                        binding.busyBar.isVisible = it.busy
                        binding.message.isVisible = it.message.isNotEmpty()
                        binding.message.text = it.message
                        binding.message.setTextColor(
                            ContextCompat.getColor(this@DataCenterActivity, if (it.isError) R.color.qq_danger else R.color.qq_success),
                        )
                        binding.btnExport.isEnabled = !it.busy && binding.passwordInput.text.length >= 6
                    }
                }
            }
        }
    }

    // ---------- 导出范围 / 日期 ----------

    private fun renderScopeChips(items: List<Pair<Long, String>>) {
        val group: ChipGroup = binding.scopeGroup
        group.removeAllViews()
        val all = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
        all.id = View.generateViewId()
        all.text = "全部角色"
        all.isChecked = true
        all.setOnClickListener {
            clearChecks(group)
            all.isChecked = true
            selectedCompanionId = 0L
        }
        group.addView(all)

        items.forEach { (id, name) ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = name
            chip.isChecked = id == selectedCompanionId
            chip.setOnClickListener {
                clearChecks(group)
                chip.isChecked = true
                selectedCompanionId = id
            }
            group.addView(chip)
        }
    }

    private fun buildRangeChips() {
        val options = listOf(0 to "全部", 7 to "7天", 30 to "30天", 90 to "90天")
        val group: ChipGroup = binding.rangeGroup
        group.removeAllViews()
        options.forEach { (days, label) ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = label
            chip.isChecked = days == recentDays
            chip.setOnClickListener {
                clearChecks(group)
                chip.isChecked = true
                recentDays = days
                binding.rangeLabel.text = "日期范围：${if (days == 0) "全部" else "最近 $days 天"}"
            }
            group.addView(chip)
        }
    }

    private fun clearChecks(group: ChipGroup) {
        for (i in 0 until group.childCount) {
            (group.getChildAt(i) as? Chip)?.isChecked = false
        }
    }

    // ---------- 导出 ----------

    private fun launchExport() {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        exportLauncher.launch("aicompanion_$stamp.aibackup")
    }

    // ---------- 导入 ----------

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
                        showPreview(preview)
                    } catch (e: Exception) {
                        vm.ui.value = DataCenterViewModel.UiState(message = "读取失败：${e.message}", isError = true)
                    }
                }
            }
            .setNegativeButton("取消", null)
            .create()
        dialog.show()
    }

    private fun showPreview(preview: ImportPreview) {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("导入预览")
            .setMessage(
                buildString {
                    appendLine("格式 v${preview.formatVersion} · 备份版本 ${preview.appVersion}")
                    appendLine("角色 ${preview.companions} · 会话 ${preview.conversations} · 消息 ${preview.messages}")
                    appendLine("长期记忆 ${preview.memories} · 记忆画像 ${preview.insights}")
                    append("附件 ${preview.attachmentsSizeBytes / 1024} KB · 冲突项 ${preview.conflicts} 个同名角色")
                },
            )
            .setPositiveButton("继续导入") { _, _ -> showStrategy() }
            .setNegativeButton("取消") { _, _ -> resetImport() }
            .setOnCancelListener { resetImport() }
            .show()
    }

    private fun showStrategy() {
        val strategies = arrayOf("合并数据（推荐）：同名角色保留本地并更新设定", "新建副本：全部作为新对象导入", "覆盖全部：清空本地后导入（危险）")
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("选择导入策略")
            .setItems(strategies) { _, which ->
                val strategy = when (which) {
                    0 -> ImportStrategy.MERGE
                    1 -> ImportStrategy.COPY
                    else -> ImportStrategy.OVERWRITE
                }
                runImport(strategy)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun runImport(strategy: ImportStrategy) {
        val label = when (strategy) {
            ImportStrategy.MERGE -> "合并数据"
            ImportStrategy.COPY -> "新建副本"
            ImportStrategy.OVERWRITE -> "覆盖全部"
        }
        vm.launch {
            try {
                vm.runImport(strategy)
                vm.ui.value = DataCenterViewModel.UiState(message = "导入完成（$label）")
            } catch (e: Exception) {
                vm.ui.value = DataCenterViewModel.UiState(message = "导入失败：${e.message}", isError = true)
            }
        }
    }

    private fun resetImport() {
        vm.importState.value = DataCenterViewModel.ImportState()
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, DataCenterActivity::class.java)
    }
}
