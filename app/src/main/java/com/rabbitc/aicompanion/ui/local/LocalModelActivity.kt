package com.rabbitc.aicompanion.ui.local

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.local.humanSize
import com.rabbitc.aicompanion.databinding.ActivityLocalModelBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 本机模型管理：下载 / 暂停 / 续传 / 删除。
 *
 * 下载跑在 ViewModel 的协程里，所以页面在前台时可靠；退到后台可能被系统冻结，
 * 但 .part 会保留，回来点「继续下载」能接着下，不用从头再来。
 */
class LocalModelActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLocalModelBinding
    private val vm: LocalModelViewModel by viewModels()

    private val adapter = LocalModelAdapter(
        onAction = { row ->
            when (row.state) {
                LocalModelViewModel.State.DOWNLOADING,
                LocalModelViewModel.State.VERIFYING,
                -> vm.cancel()
                else -> confirmDownload(row)
            }
        },
        onDelete = { row -> confirmDelete(row) },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityLocalModelBinding.inflate(layoutInflater)
        setContentView(binding.root)

        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }

        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        // 下载时进度每 200ms 变一次，默认的「变更动画」会让整张卡片淡出淡入（闪烁）。
        // 这里只有两三条静态卡片，动画本来也没意义，直接关掉。
        binding.list.itemAnimator = null

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.rows.collect {
                    adapter.submitList(it)
                    binding.footerHint.text =
                        "模型只存在本机，不会被上传。当前占用 ${humanSize(vm.totalBytes)}。"
                }
            }
        }
    }

    /**
     * 点「下载」时先讲清楚本机模型的代价。
     *
     * 为什么卡在下载这一步说：用户对「本机模型」的默认预期是「和云端一样快」，而这里是
     * 手机 CPU 逐 token 生成，一句话 5~15 秒是常态。等下载完 400MB 再抱怨就晚了，所以
     * 在**按下下载的那一刻**交代一次；每个模型只弹一次，之后不再打扰。
     */
    private fun confirmDownload(row: LocalModelViewModel.Row) {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val key = KEY_SPEED_NOTICE_PREFIX + row.spec.id
        if (prefs.getBoolean(key, false)) {
            vm.download(row.spec)
            return
        }
        val seconds = if (row.spec.recommendedContext <= 2048) "5~15 秒" else "20~60 秒"
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("下载后是在手机本地运行")
            .setMessage(
                "模型跑在手机的 CPU 上，速度受机型限制：${row.spec.displayName} 一句话通常要 $seconds，" +
                    "对话越长开头等得越久。\n\n" +
                    "想秒回的话，建议改用云端 API。要现在下载吗？（${humanSize(row.spec.sizeBytes)}，只存在本机）",
            )
            .setPositiveButton("继续下载") { _, _ ->
                prefs.edit().putBoolean(key, true).apply()
                vm.download(row.spec)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmDelete(row: LocalModelViewModel.Row) {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除「${row.spec.displayName}」？")
            .setMessage(
                "会删掉已下载的模型文件（${humanSize(row.spec.sizeBytes)}）和对应的本机 AI 服务，" +
                    "角色绑定也会一并清理。下次用需要重新下载。",
            )
            .setPositiveButton("删除") { _, _ -> vm.delete(row.spec) }
            .setNegativeButton("取消", null)
            .show()
    }

    companion object {
        /** 「速度可能受限」提示是否已经看过。按模型记，换模型会再提醒一次。 */
        private const val PREFS = "local_model_notice"
        private const val KEY_SPEED_NOTICE_PREFIX = "speed_notice_"

        fun intent(context: Context): Intent = Intent(context, LocalModelActivity::class.java)
    }
}
