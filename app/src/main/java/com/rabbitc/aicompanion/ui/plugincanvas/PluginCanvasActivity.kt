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

    private fun render(state: PluginCanvasViewModel.CanvasState) {
        binding.boardView.setSvg(state.svg)
        binding.statusText.text = when {
            state.loading -> "正在准备画布…"
            else -> state.text.ifBlank { "点击画布继续" }
        }
        binding.statusText.isVisible = state.text.isNotBlank() || state.loading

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
            val row = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(50),
                )
                gravity = Gravity.CENTER
                text = button.label
                textSize = 15f
                isClickable = true
                isFocusable = true
                isEnabled = !state.loading && (!state.done || button.exit)
                // 危险色 / 灰阶不参与换肤（AGENTS.md 硬规则），直接引用固定色。
                setTextColor(
                    if (button.exit) getColor(R.color.qq_danger)
                    else ThemeStyle.color(this@PluginCanvasActivity, R.attr.mcAccentDeep),
                )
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

    /** 返回键 / 顶部返回 / 退出按钮都走收尾：落一条 + 取棋谱 + 清插件状态。 */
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

    override fun onBackPressed() {
        exit()
    }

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
