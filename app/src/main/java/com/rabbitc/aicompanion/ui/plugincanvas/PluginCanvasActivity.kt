package com.rabbitc.aicompanion.ui.plugincanvas

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityPluginCanvasBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 插件画布页：渲染插件 SVG，点画布落子 / 触发交互，按钮完全由插件的 `panel.buttons` 声明。
 *
 * 页面本身不含任何游戏 / 业务词汇：工具名、标题、开局参数都从 Intent 传入，按钮动态生成。
 * 所以棋类、转盘、拼图、白板……只要按面板协议产出 SVG + panel 都能直接用这一页。
 *
 * 中间交互不落库，终局或退出由 [PluginCanvasViewModel] 落一条到会话。
 */
class PluginCanvasActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPluginCanvasBinding
    private lateinit var vm: PluginCanvasViewModel
    private var companionId: Long = 0L

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityPluginCanvasBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        companionId = intent.getLongExtra(EXTRA_COMPANION_ID, 0L)
        val tool = intent.getStringExtra(EXTRA_TOOL).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val startArgs = intent.getStringExtra(EXTRA_START_ARGS).orEmpty()
        if (companionId <= 0L || tool.isBlank() || startArgs.isBlank()) {
            Toast.makeText(this, "画布参数不完整", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding.title.text = title.ifBlank { tool }
        vm = ViewModelProvider(
            this,
            PluginCanvasViewModel.factory(this, companionId, tool, startArgs),
        )[PluginCanvasViewModel::class.java]

        binding.btnBack.setOnClickListener { exit() }
        binding.headBar.setOnClickListener { exit() }
        binding.boardView.setOnTapListener { nx, ny -> vm.tap(nx, ny) }

        lifecycleScope.launch {
            vm.state.collect { state -> render(state) }
        }
        lifecycleScope.launch {
            vm.event.collect { msg ->
                if (msg.isNullOrBlank()) return@collect
                Toast.makeText(this@PluginCanvasActivity, msg, Toast.LENGTH_SHORT).show()
                vm.consumeEvent()
            }
        }
    }

    /**
     * 根据当前状态刷新界面。
     * 状态集中渲染，避免多处零散更新导致不一致。
     *
     * @param state 状态
     */
    private fun render(state: PluginCanvasViewModel.CanvasState) {
        binding.boardView.setSvg(state.svg)
        // 会话记录逐条铺成列表：空记录在加载中显示一条占位，否则整卡隐藏。
        binding.recordsContainer.removeAllViews()
        binding.recordCard.isVisible = state.loading || state.records.isNotEmpty()
        if (state.loading) {
            addRecordRow("正在准备画布…", accent = true)
        } else {
            state.records.forEach { addRecordRow(it) }
        }

        // 表单由插件声明，动态铺进表单卡；无表单时整卡隐藏，不占位置。
        binding.formContainer.removeAllViews()
        binding.formCard.isVisible = state.forms.isNotEmpty() && !state.loading
        state.forms.forEachIndexed { index, form ->
            CanvasFormRenderer.render(this, form, binding.formContainer) { f, values ->
                vm.submitForm(f, values)
            }
            if (index != state.forms.lastIndex) {
                binding.formContainer.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(1),
                    ).apply { topMargin = dp(12) }
                    setBackgroundColor(getColor(R.color.qq_line))
                })
            }
        }

        // 按钮由插件声明，动态铺进操作卡；终局时禁用非退出按钮，保留退出收尾。
        binding.buttonContainer.removeAllViews()
        state.buttons.forEach { button ->
            // 图标由插件的 path 数据渲染成位图，放文字上方；坏 path 返回 null 就当纯文字按钮。
            val iconDp = dp(22)
            val iconBitmap = button.icon.takeIf { it.isNotBlank() }?.let { d ->
                com.rabbitc.aicompanion.ui.chat.PluginIconSvg.renderPath(
                    d, iconDp, buttonTextColor(button),
                )
            }
            val row = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    if (iconBitmap != null) dp(64) else dp(50),
                )
                gravity = Gravity.CENTER
                text = button.label
                textSize = 15f
                isClickable = true
                isFocusable = true
                isEnabled = !state.loading && (!state.done || button.exit)
                setTextColor(buttonTextColor(button))
                if (iconBitmap != null) {
                    setCompoundDrawablesWithIntrinsicBounds(
                        null, android.graphics.drawable.BitmapDrawable(resources, iconBitmap), null, null,
                    )
                    compoundDrawablePadding = dp(4)
                }
                setOnClickListener { vm.clickButton(button, ::requestReview, ::finish) }
            }
            binding.buttonContainer.addView(row)
            if (button != state.buttons.last()) {
                binding.buttonContainer.addView(
                    View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, dp(1),
                        ).apply { marginStart = dp(30) }
                        setBackgroundColor(getColor(R.color.qq_line))
                    },
                )
            }
        }
    }

    /** 会话记录的一行：左对齐正文，加载占位用强调色，行间细线分隔，和按钮卡视觉一致。 */
    private fun addRecordRow(content: String, accent: Boolean = false) {
        val container = binding.recordsContainer
        if (container.childCount > 0) {
            container.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(1),
                )
                setBackgroundColor(getColor(R.color.qq_line))
            })
        }
        container.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(8)
            }
            textSize = 14f
            setTextColor(
                if (accent) ThemeStyle.color(this@PluginCanvasActivity, R.attr.mcAccentDeep)
                else getColor(R.color.qq_text)
            )
            text = content
        })
    }

    /** 返回键 / 顶部返回 / 退出按钮都走收尾：取棋谱 + 清插件状态，不往会话落棋盘消息。 */
    private fun exit() {
        vm.exit(::requestReview, ::finish)
    }

    /**
     * 请 AI 复盘点评这盘棋，但**不把棋谱写进聊天记录**。
     *
     * 复用聊天页同一个 ChatViewModel（挂在 Application 的 VMStore，key 按角色），
     * 回到聊天页就能看到 AI 的点评。走 [com.rabbitc.aicompanion.ui.chat.ChatViewModel.sendReview]：
     * 棋谱只作为一次性背景进 prompt、用户消息不落库不显示，只有 AI 的点评出现在会话里。
     */
    private fun requestReview(record: String) {
        if (companionId <= 0L || record.isBlank()) return
        runCatching {
            val app = application as com.rabbitc.aicompanion.CompanionApp
            val chatVm = ViewModelProvider(
                app.chatViewModelStoreOwner,
                com.rabbitc.aicompanion.ui.chat.ChatViewModel.factory(this, companionId),
            )["single_$companionId", com.rabbitc.aicompanion.ui.chat.ChatViewModel::class.java]
            chatVm.sendReview(record)
        }.onFailure { android.util.Log.w("PluginCanvas", "send review failed", it) }
    }

    @Suppress("OVERRIDE_DEPRECATED", "DEPRECATION") // 页面返回走统一收尾；用 dispatcher 会绕过 exit() 的取棋谱 + 清理
    /**
     * 处理返回键。
     */
    override fun onBackPressed() {
        exit()
    }

    /**
     * 按钮文字 / 图标颜色：exit 或 danger 走危险色，primary 走强调色，其余用次级强调色。
     * 危险色 / 灰阶不参与换肤（AGENTS.md 硬规则），直接引用固定色。
     */
    private fun buttonTextColor(button: PluginCanvasViewModel.Button): Int = when {
        button.exit || button.style == "danger" -> getColor(R.color.qq_danger)
        button.style == "primary" -> ThemeStyle.color(this, R.attr.mcAccent)
        else -> ThemeStyle.color(this, R.attr.mcAccentDeep)
    }

    /**
     * dp 转 px。
     * 布局代码里需按屏幕密度换算。
     *
     * @param value 值
     * @return Int 类型结果
     */
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_COMPANION_ID = "companion_id"
        private const val EXTRA_TOOL = "tool"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_START_ARGS = "start_args"

        /**
         * @param tool 工具名；@param title 标题；@param startArgs 开局参数 JSON。
         */
        fun intent(
            context: Context,
            companionId: Long,
            tool: String,
            title: String,
            startArgs: String,
        ): Intent = Intent(context, PluginCanvasActivity::class.java)
            .putExtra(EXTRA_COMPANION_ID, companionId)
            .putExtra(EXTRA_TOOL, tool)
            .putExtra(EXTRA_TITLE, title)
            .putExtra(EXTRA_START_ARGS, startArgs)
    }
}
