package com.rabbitc.aicompanion.ui.soul

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.InsightHistoryEntity
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivitySoulDescEditBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 修改单条画像洞察描述独立页。
 *
 * 原先是画像页的小弹窗，改成完整页面后长描述好读好改。保存口径和
 * [SoulViewModel.editDescription] 完全一致：先把旧描述存进历史版本，再更新描述并
 * version + 1，这样「历史版本」里还查得到改之前写了什么。
 */
class SoulDescEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySoulDescEditBinding
    private val insightId: Long by lazy { intent.getLongExtra(EXTRA_INSIGHT_ID, 0L) }
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivitySoulDescEditBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 键盘弹起时把 root 底部顶到输入法上方：编辑区收缩、保存按钮保持可见可点。
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, maxOf(bars.bottom, ime))
            insets
        }
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { save() }

        load()
    }

    private fun load() {
        lifecycleScope.launch {
            val insight = withContext(Dispatchers.IO) {
                AppDatabase.get(this@SoulDescEditActivity).soulInsightDao().getById(insightId)
            }
            if (insight == null) {
                Toast.makeText(this@SoulDescEditActivity, "这条画像已不存在", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            binding.headTitle.text = "修改「${insight.dimension}」描述"
            binding.dimensionLabel.text = "维度：${insight.dimension} · 当前第 ${insight.version} 版"
            binding.textInput.setText(insight.description)
            binding.textInput.setSelection(insight.description.length)
        }
    }

    private fun save() {
        if (saving) return
        val description = binding.textInput.text?.toString().orEmpty().trim()
        if (description.isBlank()) {
            binding.textInput.error = "描述不能为空"
            return
        }
        saving = true
        binding.btnSave.isEnabled = false
        lifecycleScope.launch {
            val db = AppDatabase.get(this@SoulDescEditActivity)
            withContext(Dispatchers.IO) {
                val insight = db.soulInsightDao().getById(insightId) ?: return@withContext
                db.insightHistoryDao().insert(
                    InsightHistoryEntity(
                        insightId = insight.id,
                        version = insight.version,
                        description = insight.description,
                        confidence = insight.confidence,
                    ),
                )
                db.soulInsightDao().upsert(
                    insight.copy(
                        description = description,
                        version = insight.version + 1,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
            Toast.makeText(this@SoulDescEditActivity, "画像描述已更新", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    companion object {
        private const val EXTRA_INSIGHT_ID = "insightId"

        fun intent(context: Context, insightId: Long): Intent =
            Intent(context, SoulDescEditActivity::class.java).putExtra(EXTRA_INSIGHT_ID, insightId)
    }
}
