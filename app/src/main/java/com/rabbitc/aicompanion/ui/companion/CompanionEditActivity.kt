package com.rabbitc.aicompanion.ui.companion

import android.app.Activity.RESULT_OK
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import android.view.View
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.core.relation.AffinityTier
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import android.widget.LinearLayout
import com.rabbitc.aicompanion.ui.avatar.Gender
import com.rabbitc.aicompanion.ui.avatar.GenderPicker
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import com.rabbitc.aicompanion.databinding.ActivityCompanionEditBinding
import com.rabbitc.aicompanion.databinding.ItemSliderBinding
import com.rabbitc.aicompanion.ui.AutoSaveText
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarCropActivity
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.avatar.AvatarPresets
import com.rabbitc.aicompanion.ui.avatar.AvatarSlotView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * 角色创建 / 编辑页。
 *
 * 这是一个长表单（基础信息 + 四类性格标签 + 六个强度滑块 + 文字扮演长文本 + 预览 + 绑定服务），
 * 放在独立 Activity 里整屏滚动，不设「保存」按钮：改动任意输入或选项即自动落库，
 * 退出页面时补写最后一笔，列表页由 Room 的 Flow 自动刷新，无需回调。
 */
class CompanionEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCompanionEditBinding
    private lateinit var db: AppDatabase
    private val json = Json

    /** 0 表示新建；首次自动保存拿到 id 后回填，后续改动都更新同一条记录。 */
    private var companionId = 0L
    private var existing: CompanionEntity? = null

    // ---- 自动保存状态 ----
    /** 回填数据期间关掉自动保存，避免程序化 setText 提前建出空角色。 */
    private var loading = true
    /** 落库进行中；autoSave 借此暂停触发，避免同一角色被并发写两次。 */
    private var saving = false
    /** 落库期间又改了输入时置位；当前写完后补跑一次，防止最后一次改动被并发保护丢弃。 */
    private var saveAgain = false
    private val autoSave = AutoSaveText(lifecycleScope, enabled = { !loading && !saving }) {
        save()
    }

    private val styles = mutableSetOf<String>()
    private val dynamics = mutableSetOf<String>()
    private val emotions = mutableSetOf<String>()
    private val expressions = mutableSetOf<String>()
    private val sliders = mutableMapOf<String, Int>()

    /** MBTI 人格类型的存储值：空 = 「无」（默认）。 */
    private var mbti: String = com.rabbitc.aicompanion.core.companion.Mbti.NONE

    /** 全局自定义标签目录：编辑页只用它扩充选项和冲突规则，不在这里写库。 */
    private var customCatalog = com.rabbitc.aicompanion.core.companion.CustomTraitCatalog()

    /** 当前滑杆全集（内置 + 自定义），建行、回填、保存都读它，三处必须一致。 */
    private val allSliderKeys: List<String>
        get() = com.rabbitc.aicompanion.core.companion.CustomTraits.options(
            customCatalog, com.rabbitc.aicompanion.core.companion.CustomTraitCategory.SLIDER,
        )

    /** 关系档案：类型 + 好感度 + 扮演资料。保存时写进 personalityJson。 */
    private var relation: RelationProfile = RelationProfile()
    /** 自定义关系的文字（kind=CUSTOM 时）。 */
    private var kindCustomLabel: String = ""
    private var providerId: Long = 0L

    /** 角色级 AI 属性覆盖（总开关 + 三项）。-1 = 跟随服务。 */
    private var aiOverrideEnabled = false
    private var aiThinkingMode = 0
    private var aiTemperature = 0.8
    private var aiFileParsing = false
    private var longDoc: String = ""

    /** 选中的头像预设下标；null 表示交给角色 id 自动分配。 */
    private var avatarRef: String? = null
    /** 角色性别。只影响自称/称呼与默认头像组，不影响可选的关系类型。默认「秘密」。 */
    private var gender: Gender = Gender.SECRET
    /** 「自定义」时用户自己填的那几个字（存进档案时拼成 `CUSTOM:xxx`）。 */
    private var genderText: String = ""

    private var providers: List<AiProviderEntity> = emptyList()

    /** 上传形象图：选完先进裁剪页，确认后才存进私有目录，avatarUri 记 file: 路径。 */
    private val avatarPicker: ActivityResultLauncher<PickVisualMediaRequest> =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        cropLauncher.launch(AvatarCropActivity.intent(this, uri))
    }

    /** 接裁剪页的结果：确认就落库，点「重新选择」就把相册再打开一次。 */
    private val cropLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        when (result.resultCode) {
            RESULT_OK -> {
                val path = AvatarCropActivity.cropPathFrom(result.data)
                if (path == null) {
                    Toast.makeText(this, "裁剪结果读取失败，请重试", Toast.LENGTH_SHORT).show()
                    return@registerForActivityResult
                }
                lifecycleScope.launch {
                    val ref = withContext(Dispatchers.IO) {
                        AvatarLoader.saveCropped(this@CompanionEditActivity, path)
                    }
                    if (ref == null) {
                        Toast.makeText(this@CompanionEditActivity, "这张图片保存失败，换一张试试", Toast.LENGTH_SHORT).show()
                    } else {
                        avatarRef = ref
                        renderAvatarSelection()
                        autoSave.trigger()
                    }
                }
            }

            AvatarCropActivity.RESULT_REPICK -> {
                avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        }
    }

    /**
     * 扮演资料在独立页编辑：导入 / 另存 / 全文预览都在那一页，这里接收回传的最新文字。
     * 角色可能还没落库，所以传文本而不是 id——编辑页把文字写回 [longDoc] 即可。
     * 资料页不再 finish，编辑期间靠 [RoleplayDocActivity.takeLiveText] 在回到前台时同步，
     * 这个回调只用来兜住 finish 时投递的 ActivityResult。
     */
    private val docEditor = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val text = RoleplayDocActivity.textFrom(result.data) ?: return@registerForActivityResult
        if (text != longDoc) {
            longDoc = text.take(CompanionsViewModel.LONG_DOC_LIMIT)
            renderDoc()
            autoSave.trigger()
        }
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
        binding = ActivityCompanionEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        db = AppDatabase.get(this)
        companionId = intent.getLongExtra(EXTRA_COMPANION_ID, 0L)

        // ---- 控件绑定 ----
        binding.btnBack.setOnClickListener { finish() }
        // 整行进独立页编辑：把当前文字带过去，回来时 docEditor 收最终文字。
        binding.rowOpenDoc.setOnClickListener {
            docEditor.launch(RoleplayDocActivity.intent(this, longDoc, binding.nameInput.text?.toString().orEmpty()))
        }
        autoSave.watch(binding.nameInput, binding.customNote)

        customCatalog = com.rabbitc.aicompanion.core.companion.CustomTraitsStore.load(this)
        allSliderKeys.forEach { sliders[it] = 50 }
        buildSliders()
        buildAiOverrideControls()
        // 标签先按默认空选中铺好，首帧就有内容；角色读回来后再同步选中态，
        // 避免整组 Chip 等到 load() 结束才 addView，出现第二帧突然长出来的感觉。
        buildChipGroups()
        buildAvatars()
        binding.title.text = if (companionId == 0L) "创建角色" else "编辑角色"

        // 聊天记忆 / 心情的入口在聊天设置页（那是「这段关系」的视角）；
        // 这一页只负责改设定，不放浏览型入口
        lifecycleScope.launch { load() }
    }

    /** 从扮演资料页返回前台时，取走它在编辑期间实时回传的最新文字。 */
    override fun onResume() {
        super.onResume()
        RoleplayDocActivity.takeLiveText()?.let { text ->
            if (text != longDoc) {
                longDoc = text.take(CompanionsViewModel.LONG_DOC_LIMIT)
                renderDoc()
                autoSave.trigger()
            }
        }
    }

    /**
     * 退出前把还没到防抖时机的改动补写进库：onPause 后 lifecycleScope 会被取消，
     * 必须靠 [AutoSaveText.flush] 的独立作用域把最后一笔写完。
     */
    override fun onPause() {
        autoSave.flush()
        super.onPause()
    }

    // ---- 加载回填 ----
    /** 读取已有角色与可选服务，回填表单。 */
    private suspend fun load() {
        // 表单项很多、回填会连续触发 setText / isChecked / slider 赋值，
        // 期间由 [loading] 屏蔽自动保存，避免把半填状态写成一个新角色。
        loading = true
        providers = db.aiProviderDao().getAll()
        existing = if (companionId > 0) db.companionDao().getById(companionId) else null

        existing?.let { c ->
            binding.nameInput.setText(c.name)
            relation = RelationCodec.read(c.personalityJson).let { read ->
                // 老数据：personalityJson 里还没有关系档案时，按旧的 relationshipStage 推一个起点
                if (c.personalityJson.contains("\"${RelationProfile.KEY_KIND}\"")) {
                    read
                } else {
                    RelationCodec.legacyStageFrom(c.relationshipStage)
                }
            }
            kindCustomLabel = relation.customLabel
            applyAiOverrideValues(c)
            providerId = c.boundProviderId
            avatarRef = c.avatarUri
            val loaded = RelationCodec.read(c.personalityJson)
            gender = if (loaded.companionGender.isBlank()) {
                // 老数据没存性别：按头像预设猜一个，让头像组落在合理的一边
                Gender.fromAvatar(c.avatarUri)
            } else {
                Gender.fromKey(loaded.companionGender)
            }
            genderText = Gender.customText(loaded.companionGender)
            val p = PromptAssembler.parsePersonality(c.personalityJson)
            styles += p.styles
            dynamics += p.dynamics
            emotions += p.emotions
            expressions += p.expressions
            p.sliders.forEach { (k, v) ->
                sliders[if (k == "占有欲") "占有强度" else k] = v
            }
            mbti = p.mbti
            longDoc = p.longDoc
            // 角色加载完回填预览行（下面的 renderDoc 统一刷新），正文在独立页里看 / 改。
            binding.customNote.setText(p.customNote)
        }

        // 芯片已经在 onCreate 里铺好，这里只把读到的选中项同步上去，不再整组重建。
        syncChipSelections()
        fillGenders()
        applySliderValues()
        buildProviderChips()
        renderDoc()
        renderAvatarSelection()
        refresh()
        // 回填全部完成，此后用户的首次改动才允许触发防抖落库。
        loading = false
    }

    // ---------- 标签 ----------

    /** 内置标签 + 用户在设置页加的自定义标签，同名去重（自定义项在仓库里已挡住内置名）。 */
    private fun customOptions(category: com.rabbitc.aicompanion.core.companion.CustomTraitCategory): List<String> =
        com.rabbitc.aicompanion.core.companion.CustomTraits.options(customCatalog, category)

    /**
     * 构建ChipGroups。
     */
    private fun buildChipGroups() {
        fillMulti(
            binding.styleGroup,
            customOptions(com.rabbitc.aicompanion.core.companion.CustomTraitCategory.STYLE),
            styles,
        )
        fillMulti(
            binding.dynamicsGroup,
            customOptions(com.rabbitc.aicompanion.core.companion.CustomTraitCategory.DYNAMICS),
            dynamics,
        )
        fillMulti(
            binding.emotionGroup,
            customOptions(com.rabbitc.aicompanion.core.companion.CustomTraitCategory.EMOTION),
            emotions,
        )
        fillMulti(
            binding.expressionGroup,
            customOptions(com.rabbitc.aicompanion.core.companion.CustomTraitCategory.EXPRESSION),
            expressions,
        )
        fillMbti()
        configureRelationSection()
        // 性别芯片放进这里而不是只在 onCreate 铺一次：onCreate 时角色还没读出来，
        // 芯片会按默认值选中「秘密」，等档案加载完却没人重铺——老角色一进来性别就显示错了。
        fillGenders()
    }

    /**
     * 关系区按「新建 / 编辑」两种口径显示。
     *
     * 新建角色时关系类型和好感度是起点，必须能设；编辑角色时这两项已经是聊出来的结果，
     * 手改会和关系页的记录打架，所以整块藏起来。「锁定关系」不放在本页——
     * 它是全局开关，入口只在关系页和全局设置页，角色编辑页不该再留第三处。
     */
    private fun configureRelationSection() {
        val editing = companionId > 0L
        binding.relationKindGroup.isVisible = !editing
        binding.affinityRow.isVisible = !editing
        binding.affinitySlider.isVisible = !editing

        if (!editing) {
            fillRelationKinds()
            binding.affinitySlider.value = relation.affinity.toFloat()
            renderAffinity()
            binding.affinitySlider.addOnChangeListener { _, value, fromUser ->
                if (fromUser) {
                    relation = relation.withAffinity(value.toInt())
                    renderAffinity()
                    autoSave.trigger()
                }
            }
        }
    }

    /**
     * 数据回来后同步四组多选 Chip 的选中态。
     *
     * 不重新 [fillMulti]：那会 removeAllViews + 重新 addView，标签已经显示出来又被拆一遍，
     * 视觉上还是闪一下。直接改 isChecked 最轻，Chip 自己会重绘。
     */
    private fun syncChipSelections() {
        syncMulti(binding.styleGroup, styles)
        syncMulti(binding.dynamicsGroup, dynamics)
        syncMulti(binding.emotionGroup, emotions)
        syncMulti(binding.expressionGroup, expressions)
    }

    /**
     * 同步Multi。
     *
     * @param group group
     * @param checked 是否选中
     */
    private fun syncMulti(group: ChipGroup, checked: Set<String>) {
        for (i in 0 until group.childCount) {
            val chip = group.getChildAt(i) as? Chip ?: continue
            chip.isChecked = chip.text.toString() in checked
        }
    }

    /**
     * MBTI 芯片：无 + 16 型 + 自定义。「自定义」那颗点下去先弹输入框（见 [MbtiPicker]），
     * 填完芯片上直接显示填的字；状态只有 [mbti] 一份，填了自定义会同步取消 16 型的勾选。
     */
    private fun fillMbti() {
        MbtiPicker.bind(
            activity = this,
            group = binding.mbtiGroup,
            current = mbti,
            makeChip = { label -> newChip(binding.mbtiGroup, label) },
            onPicked = { value ->
                mbti = value
                autoSave.trigger()
            },
        )
    }

    /**
     * 填充Multi。
     *
     * @param group group
     * @param options options
     * @param checked 是否选中
     */
    private fun fillMulti(group: ChipGroup, options: List<String>, checked: MutableSet<String>) {
        group.removeAllViews()
        options.forEach { option ->
            val chip = newChip(group, option)
            chip.isChecked = option in checked
            chip.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) checked += option else checked -= option
                refresh()
                autoSave.trigger()
            }
            group.addView(chip)
        }
    }

    /**
     * 关系类型芯片。
     *
     * 走 [newChip]（`chip_qq` 那套样式）而不是手工 new Chip——
     * 手工建的和「互动风格」那些芯片长得不一样（用户明确要求统一）。
     * 全部可选，不加任何性别过滤。
     */
    private fun fillRelationKinds() {
        binding.relationKindGroup.removeAllViews()
        RelationKind.entries.forEach { kind ->
            val label = if (kind == RelationKind.CUSTOM) {
                kindCustomLabel.ifBlank { kind.label }
            } else {
                kind.label
            }
            val chip = newChip(binding.relationKindGroup, label)
            chip.isChecked = kind == relation.kind
            chip.setOnClickListener {
                if (kind == RelationKind.CUSTOM) {
                    askCustomKind(chip)
                } else {
                    relation = relation.copy(kind = kind, customLabel = "")
                    selectOnly(binding.relationKindGroup, chip)
                    autoSave.trigger()
                }
            }
            binding.relationKindGroup.addView(chip)
        }
    }

    /** ChipGroup 单选：把同组其他的都取消。 */
    private fun selectOnly(group: android.view.ViewGroup, selected: Chip) {
        for (i in 0 until group.childCount) {
            (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === selected
        }
    }

    /** 自定义关系：弹输入框写称谓，确认后连同 kind=CUSTOM 一起记进草稿。 */
    private fun askCustomKind(chip: Chip) {
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val input = android.widget.EditText(this).apply {
            hint = "比如：师徒、笔友、网友"
            setText(kindCustomLabel)
            setSelection(text.length)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            filters = arrayOf(android.text.InputFilter.LengthFilter(RelationKind.CUSTOM_MAX))
            setSingleLine(true)
        }
        val box = android.widget.FrameLayout(this).apply {
            setPadding(pad, pad / 4, pad, 0)
            addView(
                input,
                android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("自定义关系")
            .setMessage(
                "写几个字说明你们是什么关系，最多 ${RelationKind.CUSTOM_MAX} 个字。" +
                    "选定后 Ta 会按这个关系说话，AI 不会自己改掉它。",
            )
            .setView(box)
            .setPositiveButton("好") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) {
                    Toast.makeText(this, "没填内容，按原来的设置", Toast.LENGTH_SHORT).show()
                } else {
                    kindCustomLabel = text
                    relation = relation.copy(kind = RelationKind.CUSTOM, customLabel = text)
                    chip.text = text
                    selectOnly(binding.relationKindGroup, chip)
                    autoSave.trigger()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---------- 角色级 AI 属性覆盖 ----------

    /**
     * 「单独设置 AI 属性」的三项控件。
     *
     * 总开关只控制这一块显隐：打开后这个角色的温度 / 深度思考 / 文件解析覆盖所绑定的
     * AI 服务配置，在 AiServiceResolver.resolve 里应用。
     * 深度思考用两档（关 / 开），对应服务层的 0 / 2。
     */
    private fun buildAiOverrideControls() {
        binding.aiOverrideSwitch.setOnCheckedChangeListener { _, checked ->
            binding.aiOverrideBlock.isVisible = checked
            aiOverrideEnabled = checked
            autoSave.trigger()
        }
        binding.aiTempSlider.addOnChangeListener { _, value, fromUser ->
            aiTemperature = value.toDouble()
            binding.aiTempLabel.text = "温度 ${"%.2f".format(value)}"
            if (fromUser) autoSave.trigger()
        }
        binding.aiFileParsingSwitch.setOnCheckedChangeListener { _, checked ->
            aiFileParsing = checked
            autoSave.trigger()
        }
        val modes = listOf(0 to "关闭", 2 to "开启")
        modes.forEach { (value, label) ->
            val chip = newChip(binding.aiThinkingGroup, label)
            chip.tag = value
            chip.isChecked = aiThinkingMode == value
            chip.setOnClickListener {
                for (i in 0 until binding.aiThinkingGroup.childCount) {
                    (binding.aiThinkingGroup.getChildAt(i) as? Chip)?.isChecked =
                        binding.aiThinkingGroup.getChildAt(i) === chip
                }
                aiThinkingMode = value
                autoSave.trigger()
            }
            binding.aiThinkingGroup.addView(chip)
        }
    }

    /** 从已存的角色档案回填 AI 覆盖控件；-1（跟随）的项给一个可见的默认值。 */
    private fun applyAiOverrideValues(c: CompanionEntity) {
        aiOverrideEnabled = c.aiOverrideEnabled
        binding.aiOverrideSwitch.isChecked = c.aiOverrideEnabled
        binding.aiOverrideBlock.isVisible = c.aiOverrideEnabled
        aiTemperature = if (c.aiTemperature >= 0) c.aiTemperature else 0.8
        binding.aiTempSlider.value = aiTemperature.coerceIn(0.0, 1.2).toFloat()
        binding.aiTempLabel.text = "温度 ${"%.2f".format(aiTemperature)}"
        aiThinkingMode = if (c.aiThinkingMode >= 0) c.aiThinkingMode else 0
        for (i in 0 until binding.aiThinkingGroup.childCount) {
            (binding.aiThinkingGroup.getChildAt(i) as? Chip)?.isChecked =
                (binding.aiThinkingGroup.getChildAt(i) as? Chip)?.tag == aiThinkingMode
        }
        aiFileParsing = c.aiFileParsingOverride == 1
        binding.aiFileParsingSwitch.isChecked = aiFileParsing
    }

    /** 好感度数值。档位称谓（陌生人/熟悉/亲近…）不显示，避免和关系类型重复。 */
    private fun renderAffinity() {
        val tier = AffinityTier.of(relation.affinity)
        binding.affinityValue.text = relation.affinity.toString()
        binding.affinityValue.setTextColor(
            when (tier) {
                AffinityTier.HOSTILE, AffinityTier.COLD -> getColor(R.color.qq_danger)
                AffinityTier.STRANGER -> getColor(R.color.qq_muted)
                else -> ThemeStyle.color(this, R.attr.mcAccentDeep)
            },
        )
    }

    /**
     * 填充Single。
     *
     * @param group group
     * @param options options
     * @param current current
     * @param onPick on选择
     */
    private fun fillSingle(group: ChipGroup, options: List<String>, current: String, onPick: (String) -> Unit) {
        group.removeAllViews()
        options.forEach { option ->
            val chip = newChip(group, option)
            chip.isChecked = option == current
            chip.setOnClickListener {
                for (i in 0 until group.childCount) {
                    (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                }
                onPick(option)
                refresh()
                autoSave.trigger()
            }
            group.addView(chip)
        }
    }

    /**
     * newChip相关处理。
     *
     * @param group group
     * @param text 文本内容
     * @return Chip 类型结果
     */
    private fun newChip(group: ChipGroup, text: String): Chip {
        val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
        chip.id = View.generateViewId()
        chip.text = text
        return chip
    }

    // ---------- 滑块 ----------

    /**
     * 构建Sliders。
     */
    private fun buildSliders() {
        binding.sliderContainer.removeAllViews()
        allSliderKeys.forEach { key ->
            val row = ItemSliderBinding.inflate(layoutInflater, binding.sliderContainer, false)
            row.label.text = key
            row.slider.addOnChangeListener { _, v, fromUser ->
                sliders[key] = v.toInt()
                row.value.text = v.toInt().toString()
                if (fromUser) {
                    refresh()
                    autoSave.trigger()
                }
            }
            binding.sliderContainer.addView(row.root)
        }
    }

    /**
     * 应用SliderValues。
     */
    private fun applySliderValues() {
        allSliderKeys.forEachIndexed { index, key ->
            val row = binding.sliderContainer.getChildAt(index) ?: return@forEachIndexed
            val value = (sliders[key] ?: 50).coerceIn(0, 100)
            val slider = row.findViewById<com.google.android.material.slider.Slider>(R.id.slider)
            val label = row.findViewById<android.widget.TextView>(R.id.value)
            slider.value = value.toFloat()
            label.text = value.toString()
        }
    }

    // ---------- 绑定服务 ----------

    /**
     * 构建ProviderChips。
     */
    private fun buildProviderChips() {
        binding.providerGroup.removeAllViews()
        val names = listOf("默认") + providers.map { it.name }
        val ids = listOf(0L) + providers.map { it.id }
        names.forEachIndexed { index, name ->
            val chip = newChip(binding.providerGroup, name)
            chip.isChecked = ids[index] == providerId
            chip.setOnClickListener {
                for (i in 0 until binding.providerGroup.childCount) {
                    (binding.providerGroup.getChildAt(i) as? Chip)?.isChecked =
                        binding.providerGroup.getChildAt(i) === chip
                }
                providerId = ids[index]
                autoSave.trigger()
            }
            binding.providerGroup.addView(chip)
        }
    }

    // ---------- 实时反馈 ----------

    /**
     * 重新读取并刷新数据。
     */
    private fun refresh() {
        val conflicts = CompanionsViewModel.personalityConflicts(
            styles = styles.toList(),
            dynamics = dynamics.toList(),
            emotions = emotions.toList(),
            expressions = expressions.toList(),
            sliders = sliders,
            // 用户在自定义标签管理页声明的矛盾关系也进同一块警告。
            customRules = com.rabbitc.aicompanion.core.companion.CustomTraits.conflictRules(customCatalog),
        )
        binding.conflictBox.visibility = if (conflicts.isEmpty()) View.GONE else View.VISIBLE
        binding.conflictText.text = conflicts.joinToString("\n") { "· $it" }

        val chosen = styles + dynamics + emotions + expressions
        binding.previewTags.text = if (chosen.isEmpty()) {
            "还没有选择标签。挑 2-3 个最贴近的核心标签就够，太多会互相打架。"
        } else {
            chosen.joinToString("、")
        }
        binding.previewSample.text = "「" + sampleReply(styles.toList(), expressions.toList()) + "」"
    }

    /**
     * 渲染Doc。
     */
    private fun renderDoc() {
        binding.docPreview.text = longDoc
            .takeIf { it.isNotEmpty() }
            ?.let { doc ->
                val firstLine = doc.lines().firstOrNull { it.isNotBlank() }
                when {
                    firstLine == null -> "已填写 ${doc.length} 字"
                    firstLine.length > 60 -> firstLine.take(60) + "..."
                    else -> firstLine
                }
            }
            .orEmpty()
        binding.docHint.text = if (longDoc.isEmpty()) {
            "点下面的条目进入独立页：可看全文、编辑，也能从 txt / md / json 导入、另存为文件。"
        } else {
            val tokens = com.rabbitc.aicompanion.core.summary.TokenEstimator.count(longDoc)
            "已保存 ${longDoc.length} 字（上限 ${CompanionsViewModel.LONG_DOC_LIMIT} 字）· 约 $tokens Token"
        }
    }

    // ---------- 形象（按性别筛选的预设 + 上传） ----------

    /**
     * 当前展示的候选头像：男 / 女看本性别两张 + 兔子；自定义 / 秘密只看
     * avatar_2、avatar_3 和兔子（见 [AvatarPresets.forGender]）。
     * 不在这三张里的图片仍可通过最后一格自行上传。
     */
    private fun visiblePresets(): List<AvatarPresets.Preset> = AvatarPresets.forGender(gender)

    /**
     * 一格头像：外层只负责「选中环」，内层才是头像。
     *
     * [key] 是预设 key（`m1` / `f2` / `bunny`）；上传格用 null，
     * 因为上传的头像存在 `avatarRef` 里的文件路径，不会等于任何预设 key。
     */
    private class AvatarCell(
        val box: android.view.View,
        val image: com.google.android.material.imageview.ShapeableImageView?,
        val key: String?,
        /** 只有「上传」那一格有：它是一块自绘的 [AvatarSlotView]。 */
        val slot: AvatarSlotView?,
    )

    /** 每次重铺头像行都重建这份列表，选中态直接照着它画，不再靠 `getChildAt(index)` 猜下标。 */
    private val avatarCells = ArrayList<AvatarCell>()

    /**
     * 构建Avatars。
     */
    private fun buildAvatars() {
        val row = binding.avatarRowList
        row.removeAllViews()
        avatarCells.clear()

        visiblePresets().forEach { preset ->
            addAvatarCell(row, preset.key) { image ->
                image.setImageResource(preset.res)
                image.contentDescription = "${preset.gender?.label ?: "中性"}头像"
                image.setOnClickListener {
                    avatarRef = preset.key
                    renderAvatarSelection()
                    autoSave.trigger()
                }
            }
        }

        // 最后一格：上传自己的图片（沿用 FILE_PREFIX 那套）。
        // 这一格用自绘的 [AvatarSlotView]，理由见那个类的注释：ImageView 会把位图按密度再缩放一次、
        // 并且缓存上一张图的 bounds，第一次塞照片时只剩一个小点。
        val slot = AvatarSlotView(this).apply {
            contentDescription = "上传头像"
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(10) }
            setOnClickListener {
                avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        }
        row.addView(slot)
        avatarCells += AvatarCell(slot, null, null, slot)

        renderAvatarSelection()
    }

    /**
     * 预设头像格 = 56dp 外框 + 48dp 圆图。
     *
     * 环画在外框上（见 `bg_avatar_ring`）、不画在图上：ShapeableImageView 的 stroke 是**压在图上**的，
     * 3dp 描边既会啃掉头像边缘，又会因为「图片圆角」和「描边圆角」各自微小的差异
     * 看起来像一个粗圆角方框套在脸上。分层之后环是真圆，头像也不缩水。
     */
    private fun addAvatarCell(
        row: LinearLayout,
        key: String?,
        bind: (com.google.android.material.imageview.ShapeableImageView) -> Unit,
    ) {
        val boxSize = dp(56)
        val imageSize = dp(48)
        val cell = android.widget.FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(boxSize, boxSize).apply { marginEnd = dp(10) }
        }
        val image = com.google.android.material.imageview.ShapeableImageView(this).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(
                imageSize,
                imageSize,
                android.view.Gravity.CENTER,
            )
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            setShapeAppearanceModel(
                com.google.android.material.shape.ShapeAppearanceModel.builder(
                    this@CompanionEditActivity, R.style.ShapeAppearance_Metro_Avatar, 0,
                ).build(),
            )
        }
        bind(image)
        cell.addView(image)
        row.addView(cell)
        avatarCells += AvatarCell(cell, image, key, null)
    }

    /**
     * 渲染头像选中态。
     */
    private fun renderAvatarSelection() {
        // 预设格：选中就把外圈换成主色环，没选中就什么都没有
        avatarCells.filter { it.key != null }.forEach { cell ->
            cell.box.setBackgroundResource(
                if (cell.key == avatarRef) R.drawable.bg_avatar_ring else 0,
            )
            cell.image?.imageTintList = null
        }

        // 上传格：照片与选中环都由 AvatarSlotView 自己画
        val upload = avatarCells.lastOrNull { it.slot != null } ?: return
        val custom = avatarRef?.takeIf { it.startsWith(AvatarLoader.FILE_PREFIX) }
        val bitmap = AvatarLoader.customBitmap(custom)
        upload.slot?.photo = bitmap
        upload.slot?.showRing = bitmap != null
    }

    /**
     * 性别芯片：男 / 女 / 自定义 / 秘密，和上面的关系类型、下面的互动风格同一套样式（[newChip]）。
     * 选中后重新铺一遍头像行（换推荐的组），已选的头像保持不变。
     *
     * 「自定义」那颗点下去会先弹输入框（见 [GenderPicker]），填完芯片上直接显示用户写的字。
     */
    private fun fillGenders() {
        GenderPicker.bind(
            activity = this,
            group = binding.genderGroup,
            current = Gender.encode(gender, genderText),
            makeChip = { label -> newChip(binding.genderGroup, label) },
            onPicked = { value ->
                gender = Gender.fromKey(value)
                genderText = Gender.customText(value)
                // 换组只是换「先给你看哪几张」，已选的头像（avatarRef）不动
                buildAvatars()
                renderAvatarSelection()
                autoSave.trigger()
            },
        )
    }

    /**
     * dp 转 px。
     * 布局代码里需按屏幕密度换算。
     *
     * @param v v
     * @return Int 类型结果
     */
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ---- 自动保存落库 ----

    /**
     * 好感度 -> 旧的关系阶段字段。
     *
     * relationshipStage 还有别的地方在读（角色卡片副标题、分享包、老版本备份），
     * 所以每次改好感度都顺手同步一下，保证两边不会互相矛盾。
     */
    private fun stageFromAffinity(value: Int): String = when (AffinityTier.of(value)) {
        AffinityTier.HOSTILE, AffinityTier.COLD, AffinityTier.STRANGER -> "初识"
        AffinityTier.ACQUAINTED, AffinityTier.CLOSE -> "熟悉"
        AffinityTier.INTIMATE -> "亲密"
        AffinityTier.DEVOTED -> "稳定"
    }

    /**
     * 自动保存数据到持久层。
     *
     * 不 finish：用户继续编辑同一页；首次落库后把新 id 回填 [companionId] / [existing]，
     * 后续修改都更新这条记录，退出时由 [AutoSaveText.flush] 补写最后一笔。
     */
    private suspend fun save() {
        val name = binding.nameInput.text.toString().trim()
        // 名字为空时静默等待：新建角色还没有 id，不能用空名字建出一条脏记录。
        if (name.isEmpty()) return
        // 并发兜底：正在落库时不另起写事务，只置 saveAgain，本轮结束后补写最新表单。
        if (saving) {
            saveAgain = true
            return
        }
        saving = true
        try {
            val draft = PersonalityDraft(
                styles = styles.toList(),
                dynamics = dynamics.toList(),
                emotions = emotions.toList(),
                expressions = expressions.toList(),
                // 内置 + 自定义滑块一起落库；旧「支配倾向 / 掌控感」等键不再写回
                sliders = allSliderKeys.associateWith { sliders[it] ?: 50 },
                customNote = binding.customNote.text.toString().trim(),
                mbti = mbti,
                longDoc = longDoc,
            )
            val payload = json.encodeToString(PersonalityDraft.serializer(), draft)
            val current = existing
            val created = current == null
            // 总开关关闭时把三项写成 -1（跟随服务）；打开时用界面上的具体值
            val savedTemp = if (aiOverrideEnabled) aiTemperature.coerceIn(0.0, 1.2) else -1.0
            val savedThinking = if (aiOverrideEnabled) aiThinkingMode else -1
            val savedFileParsing = if (aiOverrideEnabled) (if (aiFileParsing) 1 else 0) else -1
            val base = if (current == null) {
                CompanionEntity(
                    name = name,
                    avatarUri = avatarRef,
                    personalityJson = RelationCodec.write(
                        payload,
                        relation.copy(companionGender = Gender.encode(gender, genderText)),
                    ),
                    relationshipStage = stageFromAffinity(relation.affinity),
                    boundProviderId = providerId,
                    aiOverrideEnabled = aiOverrideEnabled,
                    aiTemperature = savedTemp,
                    aiThinkingMode = savedThinking,
                    aiFileParsingOverride = savedFileParsing,
                )
            } else {
                current.copy(
                    name = name,
                    avatarUri = avatarRef ?: current.avatarUri,
                    personalityJson = RelationCodec.write(
                        payload,
                        relation.copy(companionGender = Gender.encode(gender, genderText)),
                    ),
                    relationshipStage = stageFromAffinity(relation.affinity),
                    boundProviderId = providerId,
                    updatedAt = System.currentTimeMillis(),
                    aiOverrideEnabled = aiOverrideEnabled,
                    aiTemperature = savedTemp,
                    aiThinkingMode = savedThinking,
                    aiFileParsingOverride = savedFileParsing,
                )
            }
            val saved = withContext(Dispatchers.IO) {
                val id = db.companionDao().upsert(base)
                // 手调好感度也进曲线：之前滑杆只改 personalityJson，relation_history 一直是空的，
                // 曲线画不出来。编辑已有角色且数值真的变了才记一条，note 标明「手动设置」。
                // 新建角色的 affinity 是起点，不算一次「变化」，不记。
                if (current != null) {
                    val before = RelationCodec.read(current.personalityJson).affinity
                    val diff = relation.affinity - before
                    if (diff != 0) {
                        db.relationPointDao().insert(
                            com.rabbitc.aicompanion.core.data.db.RelationPointEntity(
                                companionId = id,
                                value = relation.affinity,
                                delta = diff,
                                note = "手动设置",
                            ),
                        )
                    }
                }
                base.copy(id = id)
            }
            // 首次落库拿到的 id 回填本页：后续自动保存更新同一条，而不是反复新建角色。
            existing = saved
            companionId = saved.id
            binding.title.text = "编辑角色"
            setResult(
                if (created) RESULT_CREATED else RESULT_UPDATED,
                Intent().putExtra(EXTRA_COMPANION_ID, saved.id),
            )
            if (created) {
                Toast.makeText(this, "已创建角色「${saved.name}」", Toast.LENGTH_SHORT).show()
            }
        } finally {
            // 异常也要解锁，否则之后的自动保存与 onPause 补写都会被挡住。
            saving = false
        }
        if (saveAgain) {
            saveAgain = false
            save()
        }
    }

    companion object {
        private const val EXTRA_COMPANION_ID = "companion_id"

        /** 新建完成：回传新角色 id。 */
        const val RESULT_CREATED = RESULT_FIRST_USER + 1

        /** 编辑完成。 */
        const val RESULT_UPDATED = RESULT_FIRST_USER + 2

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param companionId 角色标识
         * @return Intent 类型结果
         */
        fun intent(context: Context, companionId: Long): Intent =
            Intent(context, CompanionEditActivity::class.java).putExtra(EXTRA_COMPANION_ID, companionId)
    }
}
