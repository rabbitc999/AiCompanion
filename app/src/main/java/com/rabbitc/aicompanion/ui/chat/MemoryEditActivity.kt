package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.summary.SummarySections
import com.rabbitc.aicompanion.core.summary.UserSummaryEdit
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityMemoryEditBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 记忆编辑独立页：改写已有记忆，或从零添加一条。
 *
 * 从「聊天记忆」页进来，有摘要时是改写，没摘要时是添加——两者共用同一个输入框和
 * [UserSummaryEdit.save]：不调模型、不读消息、不动游标，用户写的就是当前记忆。
 * 原先用弹窗，输入空间小、长文本难改，改成独立页后能专心写。
 */
class MemoryEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMemoryEditBinding
    private lateinit var db: AppDatabase

    private val conversationId: Long by lazy { intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L) }
    private val isGroup: Boolean by lazy { intent.getBooleanExtra(EXTRA_IS_GROUP, false) }
    /** true = 现在没有记忆，用户从零写一条；false = 改写已有记忆。 */
    private val isNew: Boolean by lazy { intent.getBooleanExtra(EXTRA_IS_NEW, false) }
    /** 单聊三段式：三个输入框分别改；群聊和没有标签的旧摘要仍用整段输入框。 */
    private var sectionsMode = false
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

        binding.headTitle.text = when {
            isNew && isGroup -> "添加群聊记忆"
            isNew -> "添加聊天记忆"
            isGroup -> "改写群聊记忆"
            else -> "改写聊天记忆"
        }
        if (isNew) {
            binding.hint.text = "写下你希望 Ta 记住的事，不会读取旧消息，也不会推进摘要进度。"
            binding.textInput.hint = "写下这段记忆"
        }
        binding.btnBack.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { save() }

        val counterWatcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = updateCounter()
        }
        listOf(binding.textInput, binding.currentInput, binding.pastInput, binding.coreInput)
            .forEach { it.addTextChangedListener(counterWatcher) }

        load()
    }

    private fun updateCounter() {
        // 三段模式下按拼回后的整条文本计数，和落库 / 注入 prompt 的口径一致
        val len = if (sectionsMode) composedText().length else binding.textInput.text?.length ?: 0
        binding.counter.text = "$len / ${UserSummaryEdit.LIMIT} 字"
    }

    private fun composedText(): String = SummarySections.compose(
        current = binding.currentInput.text?.toString().orEmpty(),
        past = binding.pastInput.text?.toString().orEmpty(),
        core = binding.coreInput.text?.toString().orEmpty(),
    )

    private fun load() {
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                db.conversationDao().getById(conversationId)?.summary.orEmpty()
            }
            val parsed = SummarySections.parse(text)
            // 单聊三段式（含从零添加）分三个框写；旧摘要没标签时不硬套结构，照原文整段改。
            sectionsMode = !isGroup && (isNew || parsed.isSegmented)
            binding.textInput.isVisible = !sectionsMode
            binding.sectionInputs.isVisible = sectionsMode
            if (sectionsMode) {
                binding.currentInput.setText(parsed.current)
                binding.pastInput.setText(parsed.past)
                binding.coreInput.setText(parsed.core)
                binding.hint.text = if (isNew) {
                    "三段分别写，只写其中一段也可以；不会读取旧消息，也不会推进摘要进度。"
                } else {
                    "三段分别改，保存时合成一条记忆；不会重新读旧消息，也不会推进摘要进度。"
                }
            } else {
                binding.textInput.setText(text)
                binding.textInput.setSelection(binding.textInput.text?.length ?: 0)
            }
            updateCounter()
        }
    }

    private fun save() {
        if (saving) return
        val text = if (sectionsMode) composedText() else binding.textInput.text?.toString().orEmpty()
        if (text.isBlank()) {
            if (sectionsMode) {
                binding.currentInput.error = "至少写一段再保存"
            } else {
                binding.textInput.error =
                    if (isNew) "写点什么再保存" else "记忆不能为空；要忘掉就回上一页点「删除记忆」"
            }
            return
        }
        saving = true
        binding.btnSave.isEnabled = false
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                UserSummaryEdit.save(db, conversationId, text)
            }
            Toast.makeText(this@MemoryEditActivity, if (isNew) "记忆已添加" else "记忆已改写", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    companion object {
        private const val EXTRA_CONVERSATION_ID = "conversationId"
        private const val EXTRA_IS_GROUP = "isGroup"
        private const val EXTRA_IS_NEW = "isNew"

        /** [isNew]=true 表示从零添加一条记忆（当前还没有摘要）。 */
        fun intent(context: Context, conversationId: Long, isGroup: Boolean, isNew: Boolean = false): Intent =
            Intent(context, MemoryEditActivity::class.java)
                .putExtra(EXTRA_CONVERSATION_ID, conversationId)
                .putExtra(EXTRA_IS_GROUP, isGroup)
                .putExtra(EXTRA_IS_NEW, isNew)
    }
}
