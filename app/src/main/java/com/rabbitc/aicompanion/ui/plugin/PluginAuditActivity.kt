package com.rabbitc.aicompanion.ui.plugin

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import com.rabbitc.aicompanion.CompanionApp
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.common.Paging
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityPluginAuditBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * 插件审计日志独立页：一张卡片多行文本，最新在前，每 100 行一页。
 *
 * 日志只记能力调用摘要，不含 secret / HTTP body。清空只删文件，不影响插件状态。
 */
class PluginAuditActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPluginAuditBinding
    private val manager by lazy { (application as CompanionApp).pluginManager }
    private var page = 0

    companion object {
        const val PAGE_SIZE = 100

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @return Intent 类型结果
         */
        fun intent(context: Context): Intent =
            Intent(context, PluginAuditActivity::class.java)
    }

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityPluginAuditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padRoot(binding.root)
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnClear.setOnClickListener { confirmClear() }
        binding.pagerBar.btnPrevPage.setOnClickListener {
            if (page > 0) {
                page--
                render()
            }
        }
        binding.pagerBar.btnNextPage.setOnClickListener {
            if (page < Paging.pageCount(manager.auditLog().size, PAGE_SIZE) - 1) {
                page++
                render()
            }
        }
        render()
    }

    /** 当前页日志拼成一个字符串，行间空一行；分页条复用 [Paging] 口径。 */
    private fun render() {
        val lines = manager.auditLog()
        page = Paging.clampPage(page, lines.size, PAGE_SIZE)
        val visible = Paging.slice(lines, page, PAGE_SIZE)

        binding.auditEmpty.isVisible = lines.isEmpty()
        binding.auditText.isVisible = visible.isNotEmpty()
        binding.auditText.text = visible.joinToString("\n")

        val pages = Paging.pageCount(lines.size, PAGE_SIZE)
        binding.pagerBar.root.isVisible = pages > 1
        if (pages > 1) {
            binding.pagerBar.pageInfo.text = Paging.label(page, lines.size, PAGE_SIZE)
            binding.pagerBar.btnPrevPage.isEnabled = page > 0
            binding.pagerBar.btnNextPage.isEnabled = page < pages - 1
            binding.pagerBar.btnPrevPage.alpha = if (page > 0) 1f else 0.4f
            binding.pagerBar.btnNextPage.alpha = if (page < pages - 1) 1f else 0.4f
        }
    }

    /**
     * 确认Clear。
     */
    private fun confirmClear() {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("清空审计日志")
            .setMessage("会删除全部插件调用记录，不影响插件本身。")
            .setNegativeButton("取消", null)
            .setPositiveButton("清空") { _, _ ->
                manager.clearAudit()
                page = 0
                render()
                Toast.makeText(this, "已清空", Toast.LENGTH_SHORT).show()
            }.show()
    }
}
