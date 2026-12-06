package com.rabbitc.aicompanion.ui.provider

import android.os.Bundle
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityProvidersBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * AI 服务页。预设服务商仍可全字段改写为自定义服务；
 * API Key 交由 ViewModel 走 Android Keystore 加密后只存引用。
 *
 * 从设置页的 Fragment 改成独立 Activity：它有自己的「返回=回设置」语义，
 * 而且编辑服务商本来就是整页 Activity，这页没有理由比它更"轻"。
 */
class ProvidersActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProvidersBinding

    private val vm: ProvidersViewModel by viewModels { ProvidersViewModel.factory(this) }

    /** 已经用 Toast 提示过的那一次测试，避免回到前台重新订阅时重复弹。 */
    private var lastToastSeq = 0L

    private val adapter = ProviderAdapter(
        onDefault = { vm.setDefault(it.id) },
        onTest = { vm.testConnection(it) },
        onEdit = { openEditor(it) },
        onDelete = { confirmDelete(it) },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityProvidersBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        MetroInsets.padHead(binding.headBar)

        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        binding.btnAdd.setOnClickListener { openEditor(null) }
        // AI 服务是设置页的下一层，返回就是关掉这一页
        binding.btnBack.setOnClickListener { finish() }
        // 本机模型跟「接哪个模型」是同一件事，入口收在这一页（原来在设置页里）
        binding.btnLocalModel.setOnClickListener {
            startActivity(com.rabbitc.aicompanion.ui.local.LocalModelActivity.intent(this))
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.providers.collect {
                        adapter.submitList(it)
                        binding.emptyHint.isVisible = it.isEmpty()
                    }
                }
                launch {
                    vm.test.collect { state ->
                        // 「测试中…」交给被点的那张卡片，结果一次性弹 Toast，不再占用页面版面
                        adapter.testingId = if (state.running) state.providerId else 0L
                        if (!state.running && state.result.isNotEmpty() && state.seq > lastToastSeq) {
                            lastToastSeq = state.seq
                            Toast.makeText(
                                this@ProvidersActivity,
                                state.result,
                                if (state.ok) Toast.LENGTH_SHORT else Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                }
            }
        }
    }

    private fun confirmDelete(item: AiProviderEntity) {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除「${item.name}」？")
            .setMessage("该服务的 API Key 会一并从系统安全存储中清除。")
            .setPositiveButton("删除") { _, _ -> vm.delete(item) }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---------- 编辑（整页 Activity） ----------

    private fun openEditor(existing: AiProviderEntity?) {
        startActivity(ProviderEditActivity.intent(this, existing?.id ?: 0L))
    }

    override fun onDestroy() {
        super.onDestroy()
        binding.list.adapter = null
    }
}
