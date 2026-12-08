package com.rabbitc.aicompanion.ui.plugin

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.CompanionApp
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityPluginUiBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 插件声明式 UI 的宿主页。
 *
 * 节点由插件 `render_ui(ctx)` 返回，经 [PluginUiRenderer] 转成原生 View；
 * 按钮点击回传 `on_ui_action(id, payload)`。不注入 WebView JS，节点类型白名单在
 * [com.rabbitc.aicompanion.core.plugin.PluginUiNode] 里。
 */
class PluginUiActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPluginUiBinding
    private val manager by lazy { (application as CompanionApp).pluginManager }
    private lateinit var pluginId: String
    private lateinit var point: String

    companion object {
        const val EXTRA_PLUGIN_ID = "plugin_id"
        const val EXTRA_POINT = "point"
        fun intent(context: Context, pluginId: String, point: String): Intent =
            Intent(context, PluginUiActivity::class.java)
                .putExtra(EXTRA_PLUGIN_ID, pluginId)
                .putExtra(EXTRA_POINT, point)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityPluginUiBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padRoot(binding.root)
        MetroInsets.padHead(binding.headBar)
        pluginId = intent.getStringExtra(EXTRA_PLUGIN_ID).orEmpty()
        point = intent.getStringExtra(EXTRA_POINT).orEmpty()
        binding.btnBack.setOnClickListener { finish() }
        render()
    }

    private fun render() {
        lifecycleScope.launch {
            val manifest = manager.manifestOf(pluginId)
            binding.uiTitle.text = manifest?.ui?.firstOrNull { it.point == point }?.label
                ?.ifBlank { manifest.name } ?: "插件面板"
            val ctx = """{"point":"$point","plugin_id":"$pluginId"}"""
            val root = manager.renderUi(pluginId, ctx)
            binding.uiContainer.removeAllViews()
            if (root == null) {
                Toast.makeText(this@PluginUiActivity, "插件没有提供此面板", Toast.LENGTH_SHORT).show()
                return@launch
            }
            binding.uiContainer.addView(
                PluginUiRenderer.render(this@PluginUiActivity, root) { id, payload ->
                    lifecycleScope.launch {
                        val action = runCatching { manager.onUiAction(id, payload) }.getOrNull()
                        action?.stringField("message")?.takeIf { it.isNotBlank() }?.let {
                            Toast.makeText(this@PluginUiActivity, it.take(120), Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
    }
}
