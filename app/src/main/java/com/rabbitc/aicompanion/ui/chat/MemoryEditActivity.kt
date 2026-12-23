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
import com.rabbitc.aicompanion.ui.AutoSaveText
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 记忆编辑独立页：改写已有记忆，或从零添加一条。
 *
 * 从「聊天记忆」页进来，有摘要时是改写，没摘要时是添加——两者共用同一个输入框和
 * [UserSummaryEdit.save]：不调模型、不读消息、不动游标，用户写的就是当前记忆。
 * 不设「保存」按钮：改动即自动落库，退出页面时补写最后一笔。
 */
class MemoryEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMemoryEditBinding
    private lateinit var db: AppDatabase

    private val conversationId: Long by lazy { intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L) }
    /** true = 现在没有记忆，用户从零写一条；false = 改写已有记忆。 */
    private val isNew: Boolean by lazy { intent.getBooleanExtra(EXTRA_IS_NEW, false) }
    /** 三段式：三个输入框分别改；没有标签的旧摘要仍用整段输入框。 */
    private var sectionsMode = false
    // ---- 自动保存状态 ----
    /** 回填已有摘要期间为 true，挡住程序化 setText 触发的自动保存。 */
    private var loading = true
    /** 一次落库进行中；避免并发写同一条会话摘要。 */
    private var saving = false
    /** 落库期间又有新改动时置位，当前这轮写完后再补跑一次，防止漏掉最后一笔。 */
    private var saveAgain = false
    /** 自动保存可能成功多次，但「已添加 / 已改写」只提示一次，免得 Toast 反复盖住键盘。 */
    private var notified = false
    private val autoSave = AutoSaveText(lifecycleScope, enabled = { !loading && !saving }) { save() }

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

        binding = ActivityMemoryEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)

        MetroInsets.padHead(binding.headBar)
        // 键盘弹起时把 root 底部顶到输入法上方，编辑区收缩、字数统计不被挡住。
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, maxOf(bars.bottom, ime))
            insets
        }

        binding.headTitle.text = if (isNew) "添加聊天记忆" else "改写聊天记忆"
        if (isNew) {
            binding.textInput.hint = "写下这段记忆"
        }
        // ---- 控件绑定 ----
        binding.btnBack.setOnClickListener { finish() }
        // 整段与三段式输入框都挂同一条防抖路径；load() 回填完才解除 loading 屏蔽。
        autoSave.watch(
            binding.textInput, binding.currentInput, binding.pastInput, binding.coreInput,
        )

        val counterWatcher = object : android.text.TextWatcher {
            /**
             * 文本变化前记录现场。
             *
             * @param s s
             * @param start start
             * @param count count
             * @param after after
             */
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            /**
             * 文本变化过程中处理。
             *
             * @param s s
             * @param start start
             * @param before before
             * @param count count
             */
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            /**
             * 文本变化后处理。
             *
             * @param s s
             */
            override fun afterTextChanged(s: android.text.Editable?) = updateCounter()
        }
        listOf(binding.textInput, binding.currentInput, binding.pastInput, binding.coreInput)
            .forEach { it.addTextChangedListener(counterWatcher) }

        load()
    }

    /**
     * 退出前补写最后一笔未落盘的改动：防抖计时可能还没到期，
     * 且 onPause 后 lifecycleScope 会被取消，必须靠 [AutoSaveText.flush] 的独立作用域保住这笔写入。
     */
    override fun onPause() {
        autoSave.flush()
        super.onPause()
    }

    /**
     * 更新Counter。
     */
    private fun updateCounter() {
        // 三段模式下按拼回后的整条文本计数，和落库 / 注入 prompt 的口径一致
        val len = if (sectionsMode) composedText().length else binding.textInput.text?.length ?: 0
        binding.counter.text = "$len / ${UserSummaryEdit.LIMIT} 字"
    }

    /**
     * composed文本相关处理。
     * @return String 类型结果
     */
    private fun composedText(): String = SummarySections.compose(
        current = binding.currentInput.text?.toString().orEmpty(),
        past = binding.pastInput.text?.toString().orEmpty(),
        core = binding.coreInput.text?.toString().orEmpty(),
    )

    // ---- 加载回填 ----
    /**
     * 从数据源加载数据。
     * 整段 setText 期间由 [loading] 关掉自动保存，防止把刚读出的旧摘要当成用户改写写回去。
     */
    private fun load() {
        loading = true
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                db.conversationDao().getById(conversationId)?.summary.orEmpty()
            }
            val parsed = SummarySections.parse(text)
            // 三段式（含从零添加）分三个框写；旧摘要没标签时不硬套结构，照原文整段改。
            sectionsMode = isNew || parsed.isSegmented
            binding.textInput.isVisible = !sectionsMode
            binding.sectionInputs.isVisible = sectionsMode
            if (sectionsMode) {
                binding.currentInput.setText(parsed.current)
                binding.pastInput.setText(parsed.past)
                binding.coreInput.setText(parsed.core)
            } else {
                binding.textInput.setText(text)
                binding.textInput.setSelection(binding.textInput.text?.length ?: 0)
            }
            updateCounter()
            loading = false
        }
    }

    // ---- 自动保存落库 ----
    /**
     * 自动保存数据到持久层：空白内容不落库（避免清空重写时误删已有记忆），不 finish。
     */
    private suspend fun save() {
        val text = if (sectionsMode) composedText() else binding.textInput.text?.toString().orEmpty()
        // 自动保存没有「保存」按钮把关：空文本直接跳过，防止把已有记忆误清空。
        if (text.isBlank()) return
        // 并发保护：正在写库时不另起写入，只记下「还有新内容」，本轮结束后补写。
        if (saving) {
            saveAgain = true
            return
        }
        saving = true
        try {
            withContext(Dispatchers.IO) {
                UserSummaryEdit.save(db, conversationId, text)
            }
            // 只提示一次：连续输入时反复弹 Toast 会盖住键盘。
            if (!notified) {
                notified = true
                Toast.makeText(
                    this@MemoryEditActivity,
                    if (isNew) "记忆已添加" else "记忆已改写",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        } finally {
            // 异常也要释放写锁，否则后续所有自动保存都会被 saving 挡住。
            saving = false
        }
        // 先清标志再补跑：补跑期间若又有新输入，还能再置位，不会丢最后一笔。
        if (saveAgain) {
            saveAgain = false
            save()
        }
    }

    companion object {
        private const val EXTRA_CONVERSATION_ID = "conversationId"
        private const val EXTRA_IS_NEW = "isNew"

        /** [isNew]=true 表示从零添加一条记忆（当前还没有摘要）。 */
        fun intent(context: Context, conversationId: Long, isNew: Boolean = false): Intent =
            Intent(context, MemoryEditActivity::class.java)
                .putExtra(EXTRA_CONVERSATION_ID, conversationId)
                .putExtra(EXTRA_IS_NEW, isNew)
    }
}
