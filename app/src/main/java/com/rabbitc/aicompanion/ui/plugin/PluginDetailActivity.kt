package com.rabbitc.aicompanion.ui.plugin

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.CompanionApp
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.plugin.PluginMarkdown
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityPluginDetailBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

/** 插件详情：基本信息、权限清单、卸载入口。 */
class PluginDetailActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPluginDetailBinding
    private val manager by lazy { (application as CompanionApp).pluginManager }
    private lateinit var pluginId: String

    companion object {
        const val EXTRA_PLUGIN_ID = "plugin_id"
        fun intent(context: Context, pluginId: String): Intent =
            Intent(context, PluginDetailActivity::class.java).putExtra(EXTRA_PLUGIN_ID, pluginId)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityPluginDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padRoot(binding.root)
        MetroInsets.padHead(binding.headBar)
        pluginId = intent.getStringExtra(EXTRA_PLUGIN_ID).orEmpty()
        binding.btnBack.setOnClickListener { finish() }
        binding.btnUninstall.setOnClickListener { confirmUninstall() }
        binding.btnAudit.setOnClickListener { startActivity(PluginAuditActivity.intent(this)) }
        render()
    }

    private fun render() {
        lifecycleScope.launch {
            val manifest = manager.manifestOf(pluginId) ?: run {
                Toast.makeText(this@PluginDetailActivity, "插件不存在", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            // 系统插件（内置）不可卸载：连整张卡片一起隐藏，别留一个空白卡片在那儿。
            binding.uninstallCard.isVisible = !manager.isBuiltin(pluginId)
            binding.detailInfo.text = buildString {
                append("名称：${manifest.name}\n")
                append("作者：${manifest.author}（${manifest.authorId}）\n")
                append("ID：${manifest.id}；访问别名：${manifest.authorId}.${manifest.id}\n")
                append("版本：${manifest.version}\n")
                if (manifest.minAppVersion.isNotBlank()) append("最低 App 版本：${manifest.minAppVersion}\n")
                append("类型：${manifest.kind.joinToString(" / ")}\n")
                if (manifest.commands.isNotEmpty()) append("命令：${manifest.commands.joinToString { "/$it" }}\n")
                if (manifest.tools.isNotEmpty()) append("工具：${manifest.tools.joinToString()}\n")
                append("状态：${if (manager.isEnabled(pluginId)) "已启用" else "已关闭"}")
            }
            val readme = manager.readmeOf(pluginId)
            binding.readmeCard.isVisible = readme.isNotBlank()
            if (readme.isNotBlank()) binding.detailReadme.text = PluginMarkdown.render(readme)
            // 声明了 UI 扩展点才显示入口；面板内容由 render_ui 现算，不写死在布局里
            val extPoint = manifest.ui.firstOrNull()
            binding.uiCard.isVisible = extPoint != null
            if (extPoint != null) {
                binding.btnOpenUi.text = extPoint.label.ifBlank { "打开面板" }
                binding.btnOpenUi.setOnClickListener {
                    startActivity(PluginUiActivity.intent(this@PluginDetailActivity, pluginId, extPoint.point))
                }
            }
            binding.detailPermissions.text = if (manifest.permissions.isEmpty()) {
                "无（只读自身包内文件）"
            } else {
                manifest.permissions.joinToString("\n") { "· $it" }
            }
        }
    }

    private fun confirmUninstall() {
        // 展示层第一道；真正的执行层守卫在 PluginManager.uninstall()。
        if (manager.isBuiltin(pluginId)) {
            Toast.makeText(this, "系统插件不可卸载", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("卸载插件")
            .setMessage("会同时删除该插件的设置与密钥，脚本文件不可恢复。")
            .setNegativeButton("取消", null)
            .setPositiveButton("卸载") { _, _ ->
                lifecycleScope.launch {
                    val ok = manager.uninstall(pluginId)
                    Toast.makeText(
                        this@PluginDetailActivity,
                        if (ok) "已卸载" else "系统插件不可卸载",
                        Toast.LENGTH_SHORT,
                    ).show()
                    if (ok) finish()
                }
            }.show()
    }
}
