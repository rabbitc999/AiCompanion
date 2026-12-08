package com.rabbitc.aicompanion.ui.plugin

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.CompanionApp
import com.rabbitc.aicompanion.core.plugin.PluginManifest
import com.rabbitc.aicompanion.core.plugin.PluginInstaller
import com.rabbitc.aicompanion.databinding.ActivityPluginListBinding
import com.rabbitc.aicompanion.databinding.ItemPluginRowBinding
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 插件管理页：列表 / 开关 / 导入 / 设置 / 审计。
 *
 * 沿用设置页的 QqCard + 行布局，不引入新根页面、不加返回箭头动画。
 * 插件默认全关，开关由 [PluginManager] 写入 Room 并重建 LuaState。
 */
class PluginListActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPluginListBinding
    private val manager by lazy { (application as CompanionApp).pluginManager }

    private var allManifests: List<PluginManifest> = emptyList()
    private var page = 0
    private var query = ""

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val result = PluginInstaller.import(this@PluginListActivity, uri)
            Toast.makeText(this@PluginListActivity, result, Toast.LENGTH_SHORT).show()
            render()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityPluginListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padRoot(binding.root)
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnImport.setOnClickListener { importLauncher.launch("application/zip") }
        binding.btnAuditAll.setOnClickListener { startActivity(PluginAuditActivity.intent(this)) }
        binding.pluginSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                page = 0
                renderList()
            }
        })
        binding.pagePrev.setOnClickListener {
            if (page > 0) { page--; renderList() }
        }
        binding.pageNext.setOnClickListener {
            page++
            renderList()
        }
        render()
    }

    private fun render() {
        lifecycleScope.launch {
            allManifests = runCatching { manager.scan() }
                .onFailure { Toast.makeText(this@PluginListActivity, "扫描失败：${it.message}", Toast.LENGTH_SHORT).show() }
                .getOrDefault(emptyList())
            page = 0
            renderList()
        }
    }

    /** 搜索 + 每 10 个一页；512 个插件也不会一次性塞满列表。 */
    private fun renderList() {
        val filtered = if (query.isBlank()) {
            allManifests
        } else {
            val q = query.lowercase()
            allManifests.filter { m ->
                listOf(m.id, m.name, m.author, m.authorId)
                    .plus(m.tools).plus(m.commands)
                    .any { it.contains(q, ignoreCase = true) }
            }
        }
        val pageCount = maxOf(1, (filtered.size + PAGE_SIZE - 1) / PAGE_SIZE)
        page = page.coerceIn(0, pageCount - 1)
        val start = page * PAGE_SIZE
        val visible = filtered.drop(start).take(PAGE_SIZE)

        binding.pluginList.removeAllViews()
        visible.forEach { addRow(it) }
        binding.pluginPager.isVisible = filtered.size > PAGE_SIZE
        binding.pageInfo.text = "${page + 1} / $pageCount"
        binding.pagePrev.isEnabled = page > 0
        binding.pageNext.isEnabled = page < pageCount - 1
        if (filtered.isEmpty() && query.isNotBlank()) {
            binding.pageInfo.text = "没有匹配的插件"
        }
    }

    companion object {
        private const val PAGE_SIZE = 10
    }

    private fun addRow(manifest: PluginManifest) {
        val row = ItemPluginRowBinding.inflate(LayoutInflater.from(this), binding.pluginList, false)
        row.pluginName.text = manifest.name
        val enabled = manager.isEnabled(manifest.id)
        row.pluginSwitch.isChecked = enabled
        row.pluginMeta.text = buildString {
            append("v${manifest.version}")
            if (manifest.isPrompt) append(" · 提示词")
            if (manifest.isTool) append(" · 工具")
            if (manifest.commands.isNotEmpty()) append(" · /${manifest.commands.first()}")
            if (manifest.permissions.isNotEmpty()) append(" · ${manifest.permissions.size} 项权限")
        }
        row.pluginSwitch.setOnCheckedChangeListener { _, checked ->
            lifecycleScope.launch {
                val ok = if (checked) manager.enable(manifest.id).isSuccess else {
                    manager.disable(manifest.id); true
                }
                if (!ok) {
                    row.pluginSwitch.isChecked = false
                    Toast.makeText(this@PluginListActivity, "启用失败，看审计日志", Toast.LENGTH_SHORT).show()
                }
                com.rabbitc.aicompanion.core.plugin.PluginTimerScheduler.sync(
                    this@PluginListActivity, manager.allManifests()
                )
            }
        }
        row.btnSettings.setOnClickListener {
            startActivity(PluginSettingsActivity.intent(this, manifest.id))
        }
        row.root.setOnClickListener {
            startActivity(PluginDetailActivity.intent(this, manifest.id))
        }
        binding.pluginList.addView(row.root)
    }
}
