package com.rabbitc.aicompanion.ui.data

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.backup.ImportPreview
import com.rabbitc.aicompanion.core.backup.ImportStrategy
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityBackupPreviewBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 数据中心备份的解密预览页。
 *
 * 以前解密成功后直接用 Dialog 显示几行统计，再弹一个策略选择框；信息一多就挤在
 * 小窗里，还容易误点「覆盖全部」。现在解密成功后进独立 Activity：上半部分看备份
 * 摘要与冲突，下半部分直接选导入方式，确认后把策略回传给数据中心执行导入。
 *
 * 这里只负责展示和选择，不碰数据库：备份正文仍由 DataCenterViewModel 持有，
 * 避免同一个信封在两个 Activity 里各解密一次、状态不一致。
 */
class BackupPreviewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBackupPreviewBinding

    private val preview: ImportPreview by lazy {
        ImportPreview(
            companions = intent.getIntExtra(EXTRA_COMPANIONS, 0),
            conversations = intent.getIntExtra(EXTRA_CONVERSATIONS, 0),
            messages = intent.getIntExtra(EXTRA_MESSAGES, 0),
            memories = intent.getIntExtra(EXTRA_MEMORIES, 0),
            insights = intent.getIntExtra(EXTRA_INSIGHTS, 0),
            attachmentsSizeBytes = intent.getLongExtra(EXTRA_ATTACHMENTS_SIZE, 0L),
            conflicts = intent.getIntExtra(EXTRA_CONFLICTS, 0),
            formatVersion = intent.getIntExtra(EXTRA_FORMAT_VERSION, 1),
            appVersion = intent.getStringExtra(EXTRA_APP_VERSION).orEmpty(),
            exportedAt = intent.getLongExtra(EXTRA_EXPORTED_AT, 0L),
            relationPoints = intent.getIntExtra(EXTRA_RELATION_POINTS, 0),
            moodEvents = intent.getIntExtra(EXTRA_MOOD_EVENTS, 0),
            favorites = intent.getIntExtra(EXTRA_FAVORITES, 0),
            customTraits = intent.getIntExtra(EXTRA_CUSTOM_TRAITS, 0),
        )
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
        binding = ActivityBackupPreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        MetroInsets.padHead(binding.headBar)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnCancel.setOnClickListener { finish() }
        binding.btnImport.setOnClickListener { confirmImport() }
        render()
    }

    /**
     * 根据当前状态刷新界面。
     * 状态集中渲染，避免多处零散更新导致不一致。
     */
    private fun render() {
        binding.previewMeta.text = buildString {
            appendLine("格式 v${preview.formatVersion} · 备份版本 ${preview.appVersion.ifEmpty { "未知" }}")
            append("导出时间 ${formatTime(preview.exportedAt)}")
        }

        binding.previewStats.text = buildString {
            appendLine("角色 ${preview.companions} · 会话 ${preview.conversations} · 消息 ${preview.messages}")
            if (preview.memories > 0) appendLine("旧版记忆数据 ${preview.memories}")
            if (preview.insights > 0) appendLine("旧版画像数据 ${preview.insights}")
            if (preview.relationPoints > 0) appendLine("好感度记录 ${preview.relationPoints}")
            if (preview.moodEvents > 0) appendLine("心情记录 ${preview.moodEvents}")
            if (preview.favorites > 0) appendLine("收藏 ${preview.favorites}")
            if (preview.customTraits > 0) appendLine("自定义性格标签 ${preview.customTraits}")
            append("附件 ${formatSize(preview.attachmentsSizeBytes)}")
        }

        binding.conflictBox.isVisible = preview.conflicts > 0
        if (preview.conflicts > 0) {
            binding.conflictBox.text = "检测到 ${preview.conflicts} 个同名角色；合并数据会保留本地角色并更新设定。"
        }
    }

    /**
     * 确认导入。
     */
    private fun confirmImport() {
        val strategy = when (binding.strategyGroup.checkedRadioButtonId) {
            R.id.optionCopy -> ImportStrategy.COPY
            R.id.optionOverwrite -> ImportStrategy.OVERWRITE
            else -> ImportStrategy.MERGE
        }
        // 「覆盖全部」会先清空本机数据再写入，破坏性最大，选它也还要再确认一次。
        // 合并 / 新建副本本身不动现有数据，选了就直接执行，不叠加弹窗打扰。
        if (ImportStrategy.requiresConfirm(strategy)) {
            MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
                .setTitle("覆盖全部本机数据？")
                .setMessage("当前的角色、会话与消息会先被全部清空，再写入这份备份，无法撤销。建议先导出一份现有数据。")
                .setPositiveButton("仍然覆盖") { _, _ -> finishWithStrategy(strategy) }
                .setNegativeButton("重新选择", null)
                .show()
        } else {
            finishWithStrategy(strategy)
        }
    }

    /**
     * finishWithStrategy相关处理。
     *
     * @param strategy strategy
     */
    private fun finishWithStrategy(strategy: ImportStrategy) {
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_STRATEGY, strategy.name))
        finish()
    }

    /**
     * 格式化时间。
     *
     * @param timestamp timestamp
     * @return String 类型结果
     */
    private fun formatTime(timestamp: Long): String =
        if (timestamp <= 0L) "未知"
        else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))

    /**
     * 格式化Size。
     *
     * @param bytes 字节数
     * @return String 类型结果
     */
    private fun formatSize(bytes: Long): String =
        if (bytes <= 0L) "0 KB" else "${bytes / 1024} KB"

    companion object {
        /** 回传给数据中心：用哪一个策略执行导入。 */
        const val EXTRA_STRATEGY = "strategy"

        private const val EXTRA_COMPANIONS = "companions"
        private const val EXTRA_CONVERSATIONS = "conversations"
        private const val EXTRA_MESSAGES = "messages"
        private const val EXTRA_MEMORIES = "memories"
        private const val EXTRA_INSIGHTS = "insights"
        private const val EXTRA_ATTACHMENTS_SIZE = "attachmentsSizeBytes"
        private const val EXTRA_CONFLICTS = "conflicts"
        private const val EXTRA_FORMAT_VERSION = "formatVersion"
        private const val EXTRA_APP_VERSION = "appVersion"
        private const val EXTRA_EXPORTED_AT = "exportedAt"
        private const val EXTRA_RELATION_POINTS = "relationPoints"
        private const val EXTRA_MOOD_EVENTS = "moodEvents"
        private const val EXTRA_FAVORITES = "favorites"
        private const val EXTRA_CUSTOM_TRAITS = "customTraits"

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param preview preview
         * @return Intent 类型结果
         */
        fun intent(context: Context, preview: ImportPreview): Intent =
            Intent(context, BackupPreviewActivity::class.java)
                .putExtra(EXTRA_COMPANIONS, preview.companions)
                .putExtra(EXTRA_CONVERSATIONS, preview.conversations)
                .putExtra(EXTRA_MESSAGES, preview.messages)
                .putExtra(EXTRA_MEMORIES, preview.memories)
                .putExtra(EXTRA_INSIGHTS, preview.insights)
                .putExtra(EXTRA_ATTACHMENTS_SIZE, preview.attachmentsSizeBytes)
                .putExtra(EXTRA_CONFLICTS, preview.conflicts)
                .putExtra(EXTRA_FORMAT_VERSION, preview.formatVersion)
                .putExtra(EXTRA_APP_VERSION, preview.appVersion)
                .putExtra(EXTRA_EXPORTED_AT, preview.exportedAt)
                .putExtra(EXTRA_RELATION_POINTS, preview.relationPoints)
                .putExtra(EXTRA_MOOD_EVENTS, preview.moodEvents)
                .putExtra(EXTRA_FAVORITES, preview.favorites)
                .putExtra(EXTRA_CUSTOM_TRAITS, preview.customTraits)
    }
}
