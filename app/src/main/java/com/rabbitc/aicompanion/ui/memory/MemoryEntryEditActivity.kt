package com.rabbitc.aicompanion.ui.memory

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityMemoryEntryEditBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 编辑单条长期记忆独立页。
 *
 * 原先是长期记忆页里的小弹窗，输入空间小、分类挤在一行；改成完整页面后能专心改。
 * 保存只更新 content / category，置信度、来源消息、确认 / 启用状态都不动。
 */
class MemoryEntryEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMemoryEntryEditBinding
    private val memoryId: Long by lazy { intent.getLongExtra(EXTRA_MEMORY_ID, 0L) }
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityMemoryEntryEditBinding.inflate(layoutInflater)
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
            val memory = withContext(Dispatchers.IO) {
                AppDatabase.get(this@MemoryEntryEditActivity).memoryDao().getById(memoryId)
            }
            if (memory == null) {
                Toast.makeText(this@MemoryEntryEditActivity, "这条记忆已不存在", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            binding.contentInput.setText(memory.content)
            binding.contentInput.setSelection(memory.content.length)
            setupCategories(memory.category)
        }
    }

    /** 分类单选标签：和 MemoryViewModel.CATEGORIES 保持同一套口径。 */
    private fun setupCategories(current: String) {
        val group: ChipGroup = binding.categoryGroup
        group.removeAllViews()
        var selected = current
        MemoryViewModel.CATEGORIES.forEach { option ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = option
            chip.isChecked = option == selected
            chip.setOnClickListener {
                for (i in 0 until group.childCount) {
                    (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                }
                selected = option
            }
            group.addView(chip)
        }
        binding.btnSave.tag = selected
    }

    private fun save() {
        if (saving) return
        val content = binding.contentInput.text?.toString().orEmpty().trim()
        if (content.isBlank()) {
            binding.contentInput.error = "记忆内容不能为空"
            return
        }
        val category = binding.btnSave.tag as? String ?: MemoryViewModel.CATEGORIES.last()
        saving = true
        binding.btnSave.isEnabled = false
        lifecycleScope.launch {
            val db = AppDatabase.get(this@MemoryEntryEditActivity)
            withContext(Dispatchers.IO) {
                val memory = db.memoryDao().getById(memoryId) ?: return@withContext
                db.memoryDao().upsert(memory.copy(content = content, category = category))
            }
            Toast.makeText(this@MemoryEntryEditActivity, "记忆已更新", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    companion object {
        private const val EXTRA_MEMORY_ID = "memoryId"

        fun intent(context: Context, memoryId: Long): Intent =
            Intent(context, MemoryEntryEditActivity::class.java).putExtra(EXTRA_MEMORY_ID, memoryId)
    }
}
