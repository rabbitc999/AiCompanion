package com.rabbitc.aicompanion.ui.companion

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.databinding.ActivityRoleplayDocBinding
import com.rabbitc.aicompanion.ui.AutoSaveText
import com.rabbitc.aicompanion.ui.MetroInsets
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 角色扮演资料独立页（合成一页：看全文 + 编辑 + 导入 + 另存）。
 *
 * 角色编辑页里那段资料原本挤在一个几行的输入框里，长文本很难读也难改。这里给一整页：
 * 输入框吃掉全部剩余高度，底部两个动作各司其职——导入把文件内容读进来、另存把当前文字写成 txt；
 * 文字改动自动保存，通过 [EXTRA_TEXT] 持续回传角色编辑页（角色可能还没落库，不能直接改数据库）。
 *
 * 「另存」和「导入」都走 SAF，不申请存储权限：Android 10 起分区存储不允许直接写 Downloads。
 */
class RoleplayDocActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRoleplayDocBinding
    private var initialText: String = ""
    // ---- 自动保存状态 ----
    /** 回填期间不让程序化 setText 触发自动保存。 */
    private var loading = true
    /** 文字输入与文件导入共用同一条防抖路径；回填初始文本期间由 [loading] 屏蔽。 */
    private val autoSave = AutoSaveText(lifecycleScope, enabled = { !loading }) { save() }

    private val docPicker: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            readText(uri)?.let { text ->
                binding.textInput.setText(text.take(CompanionsViewModel.LONG_DOC_LIMIT))
                binding.textInput.setSelection(binding.textInput.text?.length ?: 0)
                // 导入是程序化 setText，不会经过输入监听，需手动触发防抖回传。
                autoSave.trigger()
                Toast.makeText(this, "已导入 ${text.length} 字", Toast.LENGTH_SHORT).show()
            } ?: Toast.makeText(this, "这个文件读不出文字，换个试试", Toast.LENGTH_SHORT).show()
        }

    /** 另存：先记住当前文字，等系统文件选择器给了 uri 再真正写盘。 */
    private var pendingSaveAs: String? = null
    private val txtSaver = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri -> writePending(uri) }

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        com.rabbitc.aicompanion.core.theme.ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityRoleplayDocBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)
        // 键盘弹起时把 root 底部顶到输入法上方：长文本编辑区收缩、底部动作按钮保持可见。
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, maxOf(bars.bottom, ime))
            insets
        }

        // ---- 加载回填 ----
        initialText = intent.getStringExtra(EXTRA_TEXT).orEmpty()
        binding.textInput.setText(initialText)
        binding.textInput.setSelection(binding.textInput.text?.length ?: 0)
        updateCounter()
        loading = false
        autoSave.watch(binding.textInput)

        binding.textInput.addTextChangedListener(object : android.text.TextWatcher {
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
        })

        binding.btnBack.setOnClickListener { finish() }
        binding.btnImport.setOnClickListener { docPicker.launch(arrayOf("text/*", "application/json")) }
        binding.btnSaveAs.setOnClickListener {
            pendingSaveAs = binding.textInput.text?.toString().orEmpty()
            txtSaver.launch(defaultFileName())
        }
    }

    /**
     * 退出前补写最后一笔未落盘的改动：防抖未到期时也要把最新文字留给角色编辑页，
     * 靠 [AutoSaveText.flush] 的独立作用域完成。
     */
    override fun onPause() {
        autoSave.flush()
        super.onPause()
    }

    /**
     * 更新Counter。
     */
    private fun updateCounter() {
        val text = binding.textInput.text?.toString().orEmpty()
        val len = text.length
        // 这段资料会整段进 prompt，字数看排版、Token 看计费，两个数都要给用户看到。
        val tokens = com.rabbitc.aicompanion.core.summary.TokenEstimator.count(text)
        binding.counter.text = "$len / ${CompanionsViewModel.LONG_DOC_LIMIT} 字 · 约 $tokens Token"
    }

    // ---- 自动保存回传 ----
    /**
     * 自动保存：把最新文字持续回传角色编辑页，并留在进程内供角色编辑页回到前台时取走。
     * 不 finish，用户继续在这一页编辑；ActivityResult 只在 finish 时投递，所以 [liveText] 是实时同步的关键。
     */
    private fun save() {
        val text = binding.textInput.text?.toString().orEmpty().take(CompanionsViewModel.LONG_DOC_LIMIT)
        liveText = text
        setResult(RESULT_OK, Intent().putExtra(EXTRA_TEXT, text))
    }

    /** 读导入文件：UTF-8 严格解一次，失败退回 GBK（中文老文件的常见编码）。 */
    private fun readText(uri: Uri): String? = runCatching {
        contentResolver.openInputStream(uri)?.use { bytes ->
            val raw = bytes.readBytes()
            runCatching { String(raw, Charsets.UTF_8) }
                .getOrElse { String(raw, Charset.forName("GBK")) }
        }
    }.getOrNull()

    /**
     * default文件名称相关处理。
     * @return String 类型结果
     */
    private fun defaultFileName(): String {
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty().ifBlank { "角色" }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date())
        return "扮演资料-${name}-$stamp.txt"
    }

    /**
     * 写入Pending。
     *
     * @param uri 资源 URI
     */
    private fun writePending(uri: Uri?) {
        val text = pendingSaveAs
        pendingSaveAs = null
        if (uri == null || text == null) return
        val ok = runCatching {
            contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        }.getOrNull() != null
        Toast.makeText(
            this,
            if (ok) "已另存，共 ${text.length} 字" else "写入失败，换个位置再试一次",
            Toast.LENGTH_SHORT,
        ).show()
    }

    companion object {
        const val EXTRA_TEXT = "text"
        private const val EXTRA_NAME = "name"

        /**
         * 编辑期间的最新文字：ActivityResult 只在 finish 时投递，
         * 角色编辑页回到前台靠这里先取走，避免还没退出就被旧 longDoc 覆盖。
         */
        @Volatile
        private var liveText: String? = null

        /** 取走并清空 [liveText]；没有在编辑资料时返回 null。 */
        fun takeLiveText(): String? = liveText.also { liveText = null }

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param text 文本内容
         * @param name name
         * @return Intent 类型结果
         */
        fun intent(context: Context, text: String, name: String): Intent =
            Intent(context, RoleplayDocActivity::class.java)
                .putExtra(EXTRA_TEXT, text)
                .putExtra(EXTRA_NAME, name)

        /** 从返回的 intent 里取编辑后的资料；没编辑（取消）返回 null。 */
        fun textFrom(resultIntent: Intent?): String? =
            if (resultIntent == null) null else resultIntent.getStringExtra(EXTRA_TEXT)
    }
}
