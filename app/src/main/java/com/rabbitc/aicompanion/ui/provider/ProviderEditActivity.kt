package com.rabbitc.aicompanion.ui.provider

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.ai.RemoteModel
import com.rabbitc.aicompanion.core.data.ProviderPresets
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.databinding.ActivityProviderEditBinding
import com.rabbitc.aicompanion.ui.AutoSaveText
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * AI 服务配置页（独立 Activity）。
 *
 * 把原来塞在对话框里的表单搬成整页，字段多也不会挤在一起：
 * 预设服务商 → 名称 / Base URL / 模型 → API Key → 温度 / 最大输出 → 能力开关 → 思考模式。
 * 不设「保存」按钮：任一字段改动即自动落库，退出页面时补写最后一笔。
 */
class ProviderEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProviderEditBinding
    private val vm: ProvidersViewModel by lazy {
        ViewModelProvider(this, ProvidersViewModel.factory(this))[ProvidersViewModel::class.java]
    }

    private val providerId: Long by lazy { intent.getLongExtra(EXTRA_PROVIDER_ID, 0L) }
    private var existing: AiProviderEntity? = null
    private var thinkingMode = 0
    private var presetChips: List<Chip> = emptyList()

    // ---- 自动保存状态 ----
    /** 回填期间关掉自动保存，避免程序化 setText 提前建出空服务。 */
    private var loading = true
    /** 一次异步落库进行中；阻止防抖任务并发保存同一条服务。 */
    private var saving = false
    /** 落库期间又有新改动时置位；回调里写完后再补跑一次，避免最后一笔输入丢失。 */
    private var saveAgain = false
    /**
     * 已经加密落库的 Key 明文；输入框内容与它一致时不重复加密轮换密钥。
     * 自动保存会反复触发，若每次都重新 encrypt，会把旧引用作废且无谓地改写 Keystore。
     */
    private var savedApiKey: String? = null
    private val autoSave = AutoSaveText(lifecycleScope, enabled = { !loading && !saving }) {
        save()
    }

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityProviderEditBinding.inflate(layoutInflater)
        setContentView(binding.root)

        MetroInsets.padHead(binding.headBar)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, maxOf(bars.bottom, ime))
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnModels.setOnClickListener { fetchModels() }

        buildPresets()
        buildSliders()
        buildThinkingGroup()

        vm.load(providerId) { loaded ->
            existing = loaded
            bindValues(loaded)
        }

        // ---- 控件绑定 ----
        // 文本与开关统一走防抖；滑杆 / 芯片在各自回调里用 fromUser 区分用户操作与代码回填。
        autoSave.watch(
            binding.nameInput, binding.baseUrlInput, binding.modelInput, binding.apiKeyInput,
        )
        listOf(
            binding.streamingCheck, binding.visionCheck,
            binding.webSearchCheck, binding.fileParsingCheck,
        ).forEach { check ->
            check.setOnCheckedChangeListener { _, _ ->
                if (!loading) autoSave.trigger()
            }
        }
    }

    /**
     * 退出前补写最后一笔未落盘的改动：防抖未到期且生命周期即将结束，
     * 靠 [AutoSaveText.flush] 的独立作用域把这笔写完。
     */
    override fun onPause() {
        autoSave.flush()
        super.onPause()
    }

    // ---------- 预设 ----------

    /**
     * 构建Presets。
     */
    private fun buildPresets() {
        val chips = mutableListOf<Chip>()
        ProviderPresets.all.forEach { preset ->
            // 和角色编辑页的性别标签同一套 chip_qq 样式：可点的按钮，不是单选列表。
            val chip = layoutInflater.inflate(R.layout.chip_qq, binding.presetGroup, false) as Chip
            chip.id = View.generateViewId()
            chip.text = preset.name
            chip.setOnClickListener {
                chips.forEach { it.isChecked = false }
                chip.isChecked = true
                binding.nameInput.setText(preset.name)
                binding.baseUrlInput.setText(preset.baseUrl)
                binding.modelInput.setText(preset.defaultModel)
                markPreset(preset.name, preset.baseUrl)
                autoSave.trigger()
            }
            binding.presetGroup.addView(chip)
            chips += chip
        }
        presetChips = chips
    }

    /**
     * 标记预设相关处理。
     *
     * @param name name
     * @param baseUrl baseUrl
     */
    private fun markPreset(name: String, baseUrl: String) {
        presetChips.forEach { it.isChecked = false }
        val index = ProviderPresets.all.indexOfFirst { it.name == name && it.baseUrl == baseUrl }
        presetChips.getOrNull(index)?.isChecked = true
    }

    // ---------- 滑块 ----------

    /** 输出上限超过 1000 用 k 作单位（2048→2k、400000→400k），读起来不用数零。 */
    private fun formatTokens(value: Int): String = format(value)

    /**
     * 构建Sliders。
     */
    private fun buildSliders() {
        binding.tempSlider.addOnChangeListener { _, value, fromUser ->
            binding.tempLabel.text = "温度：${"%.2f".format(value)}"
            if (fromUser) autoSave.trigger()
        }
        binding.tokensSlider.addOnChangeListener { _, value, fromUser ->
            binding.tokensLabel.text = "最大输出：${formatTokens(value.toInt())}"
            if (fromUser) autoSave.trigger()
        }
    }

    // ---------- 思考模式 ----------

    /**
     * 构建ThinkingGroup。
     */
    private fun buildThinkingGroup() {
        val modes = listOf(0 to "跟随默认", 1 to "关闭", 2 to "开启")
        modes.forEach { (value, label) ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, binding.thinkingGroup, false) as Chip
            chip.id = View.generateViewId()
            chip.text = label
            chip.isChecked = thinkingMode == value
            chip.setOnClickListener {
                for (i in 0 until binding.thinkingGroup.childCount) {
                    (binding.thinkingGroup.getChildAt(i) as? Chip)?.isChecked =
                        binding.thinkingGroup.getChildAt(i) === chip
                }
                thinkingMode = value
                autoSave.trigger()
            }
            binding.thinkingGroup.addView(chip)
        }
    }

    /**
     * 选择ThinkingMode。
     *
     * @param value 值
     */
    private fun selectThinkingMode(value: Int) {
        thinkingMode = value
        val modes = listOf(0, 1, 2)
        for (i in 0 until binding.thinkingGroup.childCount) {
            (binding.thinkingGroup.getChildAt(i) as? Chip)?.isChecked = modes.getOrNull(i) == value
        }
    }

    // ---- 加载回填 ----
    /**
     * 绑定Values。
     *
     * @param item 条目
     */
    private fun bindValues(item: AiProviderEntity?) {
        // 整页 setText / isChecked 回填期间关掉自动保存，避免刚读出的配置被当成用户改动写回去。
        loading = true
        binding.title.text = if (item == null) "添加 AI 服务" else "编辑 AI 服务"
        val first = ProviderPresets.all.first()

        binding.nameInput.setText(item?.name ?: first.name)
        binding.baseUrlInput.setText(item?.baseUrl ?: first.baseUrl)
        binding.modelInput.setText(item?.model ?: first.defaultModel)
        binding.apiKeyInput.hint = if (item == null) "" else "留空保持不变"
        binding.streamingCheck.isChecked = item?.streaming ?: true
        binding.visionCheck.isChecked = item?.supportsVision ?: false
        binding.webSearchCheck.isChecked = item?.supportsWebSearch ?: false
        binding.fileParsingCheck.isChecked = item?.supportsFileParsing ?: false

        val temp = (item?.temperature ?: 0.8).toFloat().coerceIn(0f, 1.2f)
        binding.tempSlider.value = temp
        binding.tempLabel.text = "温度：${"%.2f".format(temp)}"

        val tokens = (item?.maxOutputTokens ?: 2048).coerceIn(TOKENS_MIN, TOKENS_MAX).let { (it / TOKENS_STEP) * TOKENS_STEP }
        binding.tokensSlider.value = tokens.toFloat()
        binding.tokensLabel.text = "最大输出：${formatTokens(tokens)}"

        selectThinkingMode(item?.thinkingMode ?: 0)
        if (item == null) {
            markPreset(first.name, first.baseUrl)
        } else {
            markPreset(item.name, item.baseUrl)
        }
        loading = false
    }

    // ---------- 模型目录 / 余额 ----------

    /**
     * fetchModels相关处理。
     */
    private fun fetchModels() {
        val baseUrl = binding.baseUrlInput.text.toString().trim()
        if (baseUrl.isBlank()) {
            toast("请先填写 API Base URL")
            return
        }
        binding.btnModels.isEnabled = false
        binding.btnModels.text = "获取中…"
        lifecycleScope.launch {
            val result = vm.loadModels(baseUrl, binding.apiKeyInput.text.toString(), existing)
            binding.btnModels.isEnabled = true
            binding.btnModels.text = "获取模型列表"
            result.onSuccess { models ->
                if (models.isEmpty()) {
                    toast("服务商没有返回模型")
                } else {
                    showModelPicker(models)
                }
            }.onFailure { toast(it.message ?: "模型列表获取失败") }
        }
    }

    /**
     * 显示ModelPicker。
     *
     * @param models models
     */
    private fun showModelPicker(models: List<RemoteModel>) {
        val labels = models.map { it.displayName }.toTypedArray()
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("选择模型（${models.size}）")
            .setItems(labels) { _, which -> applyModel(models[which]) }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 应用Model。
     *
     * @param model model
     */
    private fun applyModel(model: RemoteModel) {
        binding.modelInput.setText(model.id)
        // 服务商声明的 max_output_tokens 回填到滑块区间；超过 400k 的部分按上限收
        model.maxOutputTokens?.let { raw ->
            val tokens = raw.coerceIn(TOKENS_MIN, TOKENS_MAX).let { (it / TOKENS_STEP) * TOKENS_STEP }
            binding.tokensSlider.value = tokens.toFloat()
            binding.tokensLabel.text = "最大输出：${formatTokens(tokens)}"
        }
        if (model.inputModalities.isNotEmpty()) {
            binding.visionCheck.isChecked = model.supportsVision
        }
        autoSave.trigger()
    }

    /**
     * toast相关处理。
     *
     * @param message 消息
     */
    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // ---- 自动保存落库 ----
    /**
     * 自动保存数据到持久层：三项必填未齐时静默等待，不打断输入；不 finish。
     */
    private fun save() {
        val name = binding.nameInput.text.toString().trim()
        val baseUrl = binding.baseUrlInput.text.toString().trim()
        val model = binding.modelInput.text.toString().trim()
        // 用户还在逐项填写，未填齐时不弹错、不落库，等同「暂存」。
        if (name.isEmpty() || baseUrl.isEmpty() || model.isEmpty()) return
        // vm.save 是异步的：期间的新输入只记 saveAgain，完成后补跑，防止最后一次改动丢失。
        if (saving) {
            saveAgain = true
            return
        }
        saving = true
        val typedKey = binding.apiKeyInput.text.toString()
        // 输入框里的 Key 已加密落库过就不重复轮换密钥
        val apiKey = if (typedKey == savedApiKey) "" else typedKey
        val created = existing == null
        vm.save(
            existing = existing,
            name = name,
            baseUrl = baseUrl,
            model = model,
            apiKey = apiKey,
            temperature = binding.tempSlider.value.toDouble(),
            maxTokens = binding.tokensSlider.value.toInt(),
            streaming = binding.streamingCheck.isChecked,
            vision = binding.visionCheck.isChecked,
            webSearch = binding.webSearchCheck.isChecked,
            fileParsing = binding.fileParsingCheck.isChecked,
            thinkingMode = thinkingMode,
        ) { saved ->
            // 回填落库后的实体与 Key 明文：后续自动保存走更新，且不会重复轮换密钥。
            existing = saved
            savedApiKey = typedKey.ifBlank { null }
            binding.title.text = "编辑 AI 服务"
            // 先解锁再补跑，否则 saveAgain 会被 saving 挡住。
            saving = false
            if (created) toast("已添加服务「${saved.name}」")
            if (saveAgain) {
                saveAgain = false
                save()
            }
        }
    }

    companion object {
        private const val EXTRA_PROVIDER_ID = "providerId"
        /** 最大输出滑块区间：上限放到 400k，供长输出 / 思考模型用；步长与布局保持一致。 */
        private const val TOKENS_MIN = 256
        private const val TOKENS_MAX = 400000
        private const val TOKENS_STEP = 128

        /** 数值显示：>1000 用 k（2048→2k、400000→400k）。抽出来供单测。 */
        @JvmStatic
        fun format(value: Int): String =
            if (value > 1000) {
                "%.1f".format(value / 1000f).trimEnd('0').trimEnd('.') + "k"
            } else {
                value.toString()
            }

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param providerId providerId
         * @return Intent 类型结果
         */
        fun intent(context: Context, providerId: Long): Intent =
            Intent(context, ProviderEditActivity::class.java).putExtra(EXTRA_PROVIDER_ID, providerId)
    }
}
