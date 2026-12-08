package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.summary.UserSummaryEdit
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityMemoryEditBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 改写记忆独立页。
 *
 * 从「聊天记忆」页点「改写记忆」进来，让用户在一个完整页面里编辑那段摘要——
 * 原先用弹窗，输入空间小、长文本难改，改成独立页后能专心写。
 * 保存走 [UserSummaryEdit.save]：不调模型、不读消息、不动游标，用户写的就是当前记忆。
 */
class MemoryEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMemoryEditBinding
    private lateinit var db: AppDatabase

    private val conversationId: Long by lazy { intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L) }
    private val isGroup: Boolean by lazy { intent.getBooleanExtra(EXTRA_IS_GROUP, false) }
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityMemoryEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)

        MetroInsets.padHead(binding.headBar)
        // 键盘弹起时把 root 底部顶到输入法上方：编辑区收缩、保存按钮保持可见可点。
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, maxOf(bars.bottom, ime))
            insets
        }

        binding.headTitle.text = if (isGroup) "改写群聊记忆" else "改写聊天记忆"
        binding.btnBack.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { save() }

        binding.textInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = updateCounter()
        })

        load()
    }

    private fun updateCounter() {
        val len = binding.textInput.text?.length ?: 0
        binding.counter.text = "$len / ${UserSummaryEdit.LIMIT} 字"
    }

    private fun load() {
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                db.conversationDao().getById(conversationId)?.summary.orEmpty()
            }
            binding.textInput.setText(text)
            binding.textInput.setSelection(binding.textInput.text?.length ?: 0)
            updateCounter()
        }
    }

    private fun save() {
        if (saving) return
        val text = binding.textInput.text?.toString().orEmpty()
        if (text.isBlank()) {
            binding.textInput.error = "记忆不能为空；要忘掉就回上一页点「删除记忆」"
            return
        }
        saving = true
        binding.btnSave.isEnabled = false
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                UserSummaryEdit.save(db, conversationId, text)
            }
            Toast.makeText(this@MemoryEditActivity, "记忆已改写", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    companion object {
        private const val EXTRA_CONVERSATION_ID = "conversationId"
        private const val EXTRA_IS_GROUP = "isGroup"

        fun intent(context: Context, conversationId: Long, isGroup: Boolean): Intent =
            Intent(context, MemoryEditActivity::class.java)
                .putExtra(EXTRA_CONVERSATION_ID, conversationId)
                .putExtra(EXTRA_IS_GROUP, isGroup)
    }
}
