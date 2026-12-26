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
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import android.widget.LinearLayout
import com.rabbitc.aicompanion.ui.avatar.Gender
import com.rabbitc.aicompanion.ui.avatar.GenderPicker
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.ai.OpenAiCompatibleClient
import com.rabbitc.aicompanion.core.companion.PersonaSettings
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.setBool
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import com.rabbitc.aicompanion.core.summary.ChatSummarySettings
import com.rabbitc.aicompanion.databinding.ActivityCompanionEditBinding
import com.rabbitc.aicompanion.databinding.ItemSliderBinding
import com.rabbitc.aicompanion.ui.AutoSaveText
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarCropActivity
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.avatar.AvatarPresets
import com.rabbitc.aicompanion.ui.avatar.AvatarSlotView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * 角色创建 / 编辑页。
 *
 * 这是一个长表单（基础信息 + 角色定位与能力 + 军师设定 + 性格 + 文字扮演资料 + 关系 +
 * 角色专属记忆压缩思考 + 预览 + 绑定服务），
 * 放在独立 Activity 里整屏滚动，不设「保存」按钮：已有角色改动任意输入或选项即自动落库；
 * 新建角色只在退出本 Activity 时一次性创建（填完名字不会提前建库），
 * 列表页由 Room 的 Flow 自动刷新，无需回调。
 */
class CompanionEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCompanionEditBinding
    private lateinit var db: AppDatabase
    private val json = Json

    /** 0 表示新建；退出本页完成创建后回填 id，不再反复新建角色。 */
    private var companionId = 0L
    private var existing: CompanionEntity? = null
    /** 本页是否已经对应一条落库角色；新建角色在退出前一直为 false。 */
    private val hasSavedRole: Boolean get() = companionId > 0L || existing != null

    // ---- 自动保存状态 ----
    /** 回填数据期间关掉自动保存，避免程序化 setText 提前建出空角色。 */
    private var loading = true
    /** 落库进行中；autoSave 借此暂停触发，避免同一角色被并发写两次。 */
    private var saving = false
    /** 落库期间又改了输入时置位；当前写完后补跑一次，防止最后一次改动被并发保护丢弃。 */
    private var saveAgain = false
    /** 正在退出：屏蔽防抖自动保存，由 [finish] 统一补最后一笔，避免重复落库。 */
    private var exiting = false
    /** 新建角色只在退出时落库，填完名字或中途进子页面都不提前创建。 */
    private val autoSave = AutoSaveText(
        lifecycleScope,
        enabled = { !loading && !saving && !exiting && hasSavedRole },
    ) {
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

    /** 关系档案：类型 + 性别设定 + 自定义称谓。保存时写进 personalityJson。 */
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
    /** 角色专属「压缩时开启思考」：默认关，只影响本角色摘要归纳，不进全局设置。 */
    private var summaryThinking: Boolean = ChatSummarySettings.DEFAULT_THINKING

    // ---- 角色定位、能力开关与军师设定：与 PersonaSettings 的键一一对应 ----
    /** 角色定位：`COMPANION` / `ADVISOR`，空串 = 尚未选择；选定一次后即锁定，不可二次修改。 */
    private var personaKind: String = ""
    /** 角色类型是否已锁定：非空即代表已明确选过，芯片只展示当前类型且不再响应点击。 */
    private val personaKindLocked: Boolean get() = personaKind.isNotEmpty()
    /** 角色级情绪系统开关，缺省开启；军师默认关掉，仍可在「角色能力」里手动打开。 */
    private var moodEnabled: Boolean = PersonaSettings.DEFAULT_MOOD_ENABLED
    /** 角色级关系系统开关，缺省开启；军师默认关掉，避免输出关系称谓与关系演化。 */
    private var relationEnabled: Boolean = PersonaSettings.DEFAULT_RELATION_ENABLED
    /** 陪伴模式：默认开，开启后无论多久不联系都不责怪用户；仅陪伴类型有效。 */
    private var companionMode: Boolean = PersonaSettings.DEFAULT_COMPANION_MODE
    /** 不让 Ta 修改关系：角色级关系锁定，默认关；仅陪伴类型有效。 */
    private var relationLocked: Boolean = PersonaSettings.DEFAULT_RELATION_LOCKED
    /** 军师场景：预设标签文字或自定义文本；空 = 不限制场景。 */
    private var advisorScene: String = ""
    /** 场景是否选中「自定义」；为 true 时显示输入框，并由输入框驱动 [advisorScene]。 */
    private var advisorSceneIsCustom = false
    /** 自定义场景文本缓存：切回预设时不清空，避免来回切换丢字。 */
    private var advisorSceneCustom: String = ""
    /** 军师建议语气；空 = 不指定，重复点同一颗芯片可取消。 */
    private var advisorTone: String = ""
    /** 军师常驻背景资料（简历要点 / 求职状态 / 对方偏好）。 */
    private var advisorProfile: String = ""
    /** 本次编辑是否已就「切军师自动关情绪 / 关系」提示过一次，避免反复切档刷 Toast。 */
    private var advisorDisableHintShown = false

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
        autoSave.watch(binding.nameInput)
        // 压缩思考是本角色专属设置，改动随表单一起写进 personalityJson，与其他角色互不影响
        binding.summaryThinkingSwitch.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            summaryThinking = checked
            autoSave.trigger()
        }
        // ---- 角色能力与军师文本输入 ----
        // 情绪 / 关系两项为本角色级权限开关：缺省开启，改动即时落库，不影响其他角色。
        binding.moodEnabledSwitch.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            moodEnabled = checked
            autoSave.trigger()
        }
        binding.relationEnabledSwitch.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            relationEnabled = checked
            autoSave.trigger()
        }
        // 陪伴模式：仅陪伴类型有效，军师定位下置灰禁用；改动走角色草稿自动保存
        binding.companionModeSwitch.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            companionMode = checked
            autoSave.trigger()
        }
        // 自定义场景与背景资料都是防抖自动保存；回填期间由 loading 屏蔽，避免半填状态落库。
        binding.advisorSceneInput.doAfterTextChanged { editable ->
            if (loading) return@doAfterTextChanged
            val text = editable?.toString().orEmpty().trim()
            advisorSceneCustom = text
            if (advisorSceneIsCustom) advisorScene = text
            autoSave.trigger()
        }
        binding.advisorProfileInput.doAfterTextChanged { editable ->
            if (loading) return@doAfterTextChanged
            advisorProfile = editable?.toString().orEmpty()
            autoSave.trigger()
        }
        // 「不让 Ta 修改关系」已改为角色级设置（存 personalityJson），
        // 仅陪伴类型可见，聊天全局设置页与 app_settings 不再读写旧锁键。
        binding.relationLockSwitch.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            relationLocked = checked
            autoSave.trigger()
        }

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
     * 临时离开（切后台 / 进子页面）时补写还没到防抖时机的改动。
     *
     * onPause 后 lifecycleScope 会被取消，必须靠 [AutoSaveText.flush] 的独立作用域把最后一笔写完；
     * 新建角色由 [autoSave] 的 `hasSavedRole` 门控，这里不会提前建库，真正创建只在 [finish]。
     */
    override fun onPause() {
        autoSave.flush()
        super.onPause()
    }

    /**
     * 退出本页时完成最后一笔落库；**新建角色只在这一刻才真正创建**。
     *
     * 为什么不用防抖自动保存：填完名字就立刻写库会让用户误以为「已经建好了」，
     * 后面还没选角色类型 / 填军师资料就退出也来不及补；改成退出时一次性落库，
     * 既能保证所有字段一起保存，也能在用户放弃（名字为空直接返回）时不留脏角色。
     *
     * 用 `runBlocking` 等本地 Room 写入完成再调 `super.finish()`：
     * - `setResult(RESULT_CREATED)` 必须在 finish 之前设置，否则调用方收不到新角色 id；
     * - [saving] 为真时先等在途自动保存结束，避免最后一次改动被并发保护丢弃。
     */
    override fun finish() {
        if (exiting) {
            super.finish()
            return
        }
        exiting = true
        runBlocking {
            while (saving) delay(20L)
            save()
            while (saving) delay(20L)
        }
        super.finish()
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
            relation = RelationCodec.read(c.personalityJson)
            kindCustomLabel = relation.customLabel
            applyAiOverrideValues(c)
            providerId = c.boundProviderId
            avatarRef = c.avatarUri
            gender = if (relation.companionGender.isBlank()) {
                // 老数据没存性别：按头像预设猜一个，让头像组落在合理的一边
                Gender.fromAvatar(c.avatarUri)
            } else {
                Gender.fromKey(relation.companionGender)
            }
            genderText = Gender.customText(relation.companionGender)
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
            summaryThinking = ChatSummarySettings.thinkingOf(c.personalityJson)
            // 角色定位 / 能力 / 军师设定统一走 PersonaSettings 读取，老角色缺键自动回落默认。
            // 老角色（已落库）缺 personaKind 时自动归为陪伴并锁定；
            // 只有新建角色才保留「未选」状态，供本页首次选择一次。
            personaKind = if (companionId > 0L) {
                PersonaSettings.kindOf(c.personalityJson)
            } else {
                PersonaSettings.selectedKindOf(c.personalityJson).orEmpty()
            }
            moodEnabled = PersonaSettings.moodEnabledOf(c.personalityJson)
            relationEnabled = PersonaSettings.relationEnabledOf(c.personalityJson)
            companionMode = PersonaSettings.companionModeOf(c.personalityJson)
            relationLocked = PersonaSettings.relationLockedOf(c.personalityJson)
            advisorScene = PersonaSettings.advisorSceneOf(c.personalityJson)
            advisorTone = PersonaSettings.advisorToneOf(c.personalityJson)
            advisorProfile = PersonaSettings.advisorProfileOf(c.personalityJson)
            // 场景既是预设也是自由文本：命中预设就勾预设，否则归到「自定义」并把原文填进输入框。
            advisorSceneIsCustom = advisorScene.isNotBlank() && advisorScene !in advisorScenePresets
            advisorSceneCustom = if (advisorSceneIsCustom) advisorScene else ""
        }
        binding.summaryThinkingSwitch.isChecked = summaryThinking
        // 回填在 loading=true 期间完成，开关监听器不会触发自动保存。
        binding.moodEnabledSwitch.isChecked = moodEnabled
        binding.relationEnabledSwitch.isChecked = relationEnabled
        binding.companionModeSwitch.isChecked = companionMode
        binding.relationLockSwitch.isChecked = relationLocked
        binding.advisorSceneInput.setText(advisorSceneCustom)
        binding.advisorProfileInput.setText(advisorProfile)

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
        // 角色定位与军师设定的芯片首帧先按默认值铺好，load() 读完档案再同步选中态。
        fillPersonaKind()
        fillAdvisorSceneChips()
        fillAdvisorToneChips()
        renderPersonaSections()
        configureRelationSection()
        // 性别芯片放进这里而不是只在 onCreate 铺一次：onCreate 时角色还没读出来，
        // 芯片会按默认值选中「秘密」，等档案加载完却没人重铺——老角色一进来性别就显示错了。
        fillGenders()
    }

    /**
     * 关系区：新建 / 编辑都能直接设定关系类型；「锁定关系」是本页和全局设置页共用的全局开关。
     *
     * 关系原本在独立的关系页里改，现在页已删除，角色编辑页就是唯一入口。
     */
    private fun configureRelationSection() {
        fillRelationKinds()
    }

    /**
     * 数据回来后同步四组多选 Chip 与关系类型 Chip 的选中态。
     *
     * 不重新 [fillMulti]：那会 removeAllViews + 重新 addView，标签已经显示出来又被拆一遍，
     * 视觉上还是闪一下。直接改 isChecked 最轻，Chip 自己会重绘。
     * 关系类型是单选，回填时需要重建以反映自定义称谓文本。
     */
    private fun syncChipSelections() {
        syncMulti(binding.styleGroup, styles)
        syncMulti(binding.dynamicsGroup, dynamics)
        syncMulti(binding.emotionGroup, emotions)
        syncMulti(binding.expressionGroup, expressions)
        fillPersonaKind()
        fillAdvisorSceneChips()
        fillAdvisorToneChips()
        renderPersonaSections()
        fillRelationKinds()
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
                    applyKindSelection(kind, "", chip)
                }
            }
            binding.relationKindGroup.addView(chip)
        }
    }

    /**
     * 应用一次关系类型选择；编辑已有角色时先二次确认，避免手滑把聊出来的关系改掉。
     *
     * 这里改的只是「现在的设定」，聊天记忆不会跟着变：直接把仇人改成情侣，
     * Ta 仍按旧账说话，输出就会前后矛盾。取消时恢复选中态，不留「看着改了其实没存」。
     */
    private fun applyKindSelection(kind: RelationKind, customLabel: String, chip: Chip) {
        val commit = {
            relation = relation.copy(kind = kind, customLabel = customLabel)
            kindCustomLabel = customLabel
            fillRelationKinds()
            autoSave.trigger()
        }
        if (companionId <= 0L || (kind == relation.kind && customLabel == kindCustomLabel)) {
            commit()
            return
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("要手动改关系了？")
            .setMessage(
                "这里改的是现在的设定，Ta 的记忆不会跟着改。" +
                    "比如把仇人改成情侣，Ta 可能还按旧账跟你拌嘴，说出来的话就对不上。\n\n" +
                    "想让关系自然转过来，就在聊天里慢慢推动；这里更适合修正写错的地方。",
            )
            .setPositiveButton("继续改") { _, _ -> commit() }
            .setNegativeButton("先不改") { _, _ ->
                chip.isChecked = false
                fillRelationKinds()
            }
            .show()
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
                    applyKindSelection(RelationKind.CUSTOM, text, chip)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---------- 角色定位与军师设定 ----------

    /**
     * 角色定位单选芯片：陪伴 / 军师，**只允许选择一次**，选定后不可二次修改。
     *
     * 复用 [newChip] 的 `chip_qq` 样式，和性别 / MBTI / 关系类型保持一致；
     * 用 `setOnClickListener` 而不是选中监听，避免回填 `isChecked` 时误触发保存。
     * 已锁定时只铺当前类型的禁用芯片并显示说明，避免给「能点」的错觉。
     */
    private fun fillPersonaKind() {
        binding.personaKindGroup.removeAllViews()
        val allOptions = listOf(
            "陪伴" to PersonaSettings.KIND_COMPANION,
            "军师" to PersonaSettings.KIND_ADVISOR,
        )
        val options = if (personaKindLocked) {
            allOptions.filter { it.second == personaKind }
        } else {
            allOptions
        }
        options.forEach { (label, kind) ->
            val chip = newChip(binding.personaKindGroup, label)
            chip.tag = kind
            chip.isChecked = kind == personaKind
            if (personaKindLocked) {
                chip.isEnabled = false
            } else {
                chip.setOnClickListener {
                    // 回填期间或首帧铺芯片时的程序化点击不落库。
                    if (loading) return@setOnClickListener
                    applyPersonaKind(kind)
                }
            }
            binding.personaKindGroup.addView(chip)
        }
    }

    /**
     * 应用首次角色定位选择。
     *
     * 边界：
     * - [personaKindLocked] 为真时直接返回：角色类型一旦选定就不可二次修改，
     *   避免陪伴 / 军师来回切换导致同一会话里 Prompt 契约与关系档案前后矛盾；
     * - 切到军师时自动把情绪 / 关系两项能力关掉，并把陪伴模式与关系锁定复位到缺省
     *   （军师只给沟通建议，不演情绪、不演化关系、不演久别重逢），
     *   用一次 Toast 说明来源，不弹确认框（这是首次设定，不属高风险操作）；
     * - 军师定位下「角色能力」三项开关置灰禁用，不再允许手动打开情绪 / 关系 / 陪伴模式。
     */
    private fun applyPersonaKind(kind: String) {
        if (personaKindLocked || kind == personaKind) return
        personaKind = kind
        // 选定即锁定：重铺芯片，只保留当前类型且不可再点。
        fillPersonaKind()
        if (kind == PersonaSettings.KIND_ADVISOR) {
            moodEnabled = false
            relationEnabled = false
            companionMode = PersonaSettings.DEFAULT_COMPANION_MODE
            relationLocked = PersonaSettings.DEFAULT_RELATION_LOCKED
            // 程序化 isChecked 会走开关监听器，那里同样会触发 autoSave；这里写状态保证一致性。
            binding.moodEnabledSwitch.isChecked = false
            binding.relationEnabledSwitch.isChecked = false
            binding.companionModeSwitch.isChecked = companionMode
            binding.relationLockSwitch.isChecked = relationLocked
            if (!advisorDisableHintShown) {
                advisorDisableHintShown = true
                Toast.makeText(
                    this,
                    "军师角色已关闭并禁用情绪系统和关系系统",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
        renderPersonaSections()
        autoSave.trigger()
    }

    /**
     * 按角色定位同步表单卡片的显隐。
     *
     * 军师只给沟通策略与措辞建议，不扮演角色本身：
     * - 显示「军师设定」卡（场景 / 语气 / 常驻背景资料），自定义场景输入框仅在选中「自定义」时展开；
     * - 整张隐藏「性格」「文字扮演资料」「你们的关系」「人格预览」四张陪伴专属卡，
     *   避免给顾问摆出伴侣人格、关系称谓与示例回复，也省掉无意义的预览调用；
     * - 禁用「情绪系统」「关系系统」「陪伴模式」三项开关（置灰不可点），
     *   军师只做沟通建议，不演情绪、不演化关系、不演「久别重逢」；
     * - 「不让 Ta 修改关系」位于陪伴专属卡片内，军师定位下随卡片整张 gone。
     *
     * 隐藏只作用于界面：已有档案里的性格 / 扮演资料 / 关系字段原样保留，不丢数据；
     * 角色类型选定后不可二次修改，因此不会切回陪伴。
     */
    private fun renderPersonaSections() {
        val advisor = personaKind == PersonaSettings.KIND_ADVISOR
        binding.advisorBlock.isVisible = advisor
        binding.advisorSceneInput.isVisible = advisor && advisorSceneIsCustom
        // ---- 陪伴专属卡片：军师定位下整张 gone，不占空间 ----
        val companionVisible = !advisor
        binding.companionTraitsCard.isVisible = companionVisible
        binding.companionPreviewCard.isVisible = companionVisible
        // ---- 军师不演情绪也不演化关系：三项能力开关置灰禁用，保留可见以便说明当前状态 ----
        binding.moodEnabledSwitch.isEnabled = companionVisible
        binding.relationEnabledSwitch.isEnabled = companionVisible
        binding.companionModeSwitch.isEnabled = companionVisible
    }

    /**
     * 军师场景芯片：四个预设 + 「自定义」，单选即生效。
     *
     * 选中预设时把标签本身写进 [advisorScene]（模板按 `当前场景：xxx` 直接渲染）；
     * 选中「自定义」时显示输入框并由它提供 [advisorScene]，切走预设再切回来仍保留上次输入的文字。
     */
    private fun fillAdvisorSceneChips() {
        val options = advisorScenePresets + ADVISOR_SCENE_CUSTOM
        binding.advisorSceneGroup.removeAllViews()
        options.forEach { label ->
            val chip = newChip(binding.advisorSceneGroup, label)
            chip.isChecked = if (label == ADVISOR_SCENE_CUSTOM) {
                advisorSceneIsCustom
            } else {
                !advisorSceneIsCustom && advisorScene == label
            }
            chip.setOnClickListener {
                // 回填期间不响应用户以外的变更。
                if (loading) return@setOnClickListener
                advisorSceneIsCustom = label == ADVISOR_SCENE_CUSTOM
                advisorScene = if (advisorSceneIsCustom) advisorSceneCustom else label
                fillAdvisorSceneChips()
                renderPersonaSections()
                autoSave.trigger()
            }
            binding.advisorSceneGroup.addView(chip)
        }
    }

    /**
     * 军师语气芯片：单选即生效；再点一次已选中的芯片可清空，因为语气是可选项。
     */
    private fun fillAdvisorToneChips() {
        binding.advisorToneGroup.removeAllViews()
        advisorTones.forEach { label ->
            val chip = newChip(binding.advisorToneGroup, label)
            chip.isChecked = advisorTone == label
            chip.setOnClickListener {
                if (loading) return@setOnClickListener
                advisorTone = if (advisorTone == label) "" else label
                fillAdvisorToneChips()
                autoSave.trigger()
            }
            binding.advisorToneGroup.addView(chip)
        }
    }

    // ---------- 角色级 AI 属性覆盖 ----------

    /**
     * 「单独设置 AI 属性」的三项控件。
     *
     * 总开关只控制这一块显隐：打开后这个角色的温度 / 深度思考 / 文件解析覆盖所绑定的
     * AI 服务配置，在 AiServiceResolver.resolve 里应用。
     * 深度思考用 MaterialSwitch：勾选写 2（开启）、取消写 0（关闭），与 OpenAiCompatibleClient
     * 的服务层编码保持一致；总开关关闭时三项统一按 -1（跟随服务）落库。
     */
    private fun buildAiOverrideControls() {
        binding.aiOverrideSwitch.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            binding.aiOverrideBlock.isVisible = checked
            aiOverrideEnabled = checked
            autoSave.trigger()
        }
        // 温度行与性格强度一致：左标题、中滑杆、右实时数值（隐藏 Slider 自带气泡）
        binding.aiTempSlider.addOnChangeListener { _, value, fromUser ->
            aiTemperature = value.toDouble()
            binding.aiTempValue.text = "%.2f".format(value)
            if (fromUser) autoSave.trigger()
        }
        binding.aiFileParsingSwitch.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            aiFileParsing = checked
            autoSave.trigger()
        }
        // ---- 深度思考开关：勾选 = 开启(2)，取消 = 关闭(0)；回填期间忽略程序化赋值 ----
        binding.aiThinkingGroup.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            aiThinkingMode = if (checked) 2 else 0
            autoSave.trigger()
        }
    }

    /** 从已存的角色档案回填 AI 覆盖控件；-1（跟随）的项给一个可见的默认值。 */
    private fun applyAiOverrideValues(c: CompanionEntity) {
        aiOverrideEnabled = c.aiOverrideEnabled
        binding.aiOverrideSwitch.isChecked = c.aiOverrideEnabled
        binding.aiOverrideBlock.isVisible = c.aiOverrideEnabled
        aiTemperature = if (c.aiTemperature >= 0) c.aiTemperature else 0.8
        binding.aiTempSlider.value = aiTemperature.coerceIn(0.0, OpenAiCompatibleClient.MAX_TEMPERATURE).toFloat()
        binding.aiTempValue.text = "%.2f".format(aiTemperature)
        aiThinkingMode = if (c.aiThinkingMode >= 0) c.aiThinkingMode else 0
        binding.aiThinkingGroup.isChecked = aiThinkingMode == 2
        aiFileParsing = c.aiFileParsingOverride == 1
        binding.aiFileParsingSwitch.isChecked = aiFileParsing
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
                    else -> firstLine + "..."
                }
            }
            .orEmpty()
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
     * 把当前表单落库（已有角色由防抖自动保存调用；新建角色只在 [finish] 退出时调用一次）。
     *
     * 首次落库后把新 id 回填 [companionId] / [existing]，后续修改都更新同一条记录，
     * 不会反复新建角色；名字为空时静默返回，不建出脏记录。
     */
    private suspend fun save() {
        val name = binding.nameInput.text.toString().trim()
        // 名字为空时静默等待 / 放弃创建：不能用空名字建出一条脏记录。
        if (name.isEmpty()) return
        // 并发兜底：正在落库时不另起写事务，只置 saveAgain，本轮结束后补写最新表单。
        if (saving) {
            saveAgain = true
            return
        }
        saving = true
        try {
            // 类型为空时一律自动补陪伴：老角色在 load() 已锁定，新建角色若没选类型直接退出也自动归陪伴。
            val savedPersonaKind = personaKind.ifEmpty { PersonaSettings.KIND_COMPANION }
            val draft = PersonalityDraft(
                styles = styles.toList(),
                dynamics = dynamics.toList(),
                emotions = emotions.toList(),
                expressions = expressions.toList(),
                // 内置 + 自定义滑块一起落库；旧「支配倾向 / 掌控感」等键不再写回
                sliders = allSliderKeys.associateWith { sliders[it] ?: 50 },
                mbti = mbti,
                longDoc = longDoc,
                summaryThinking = summaryThinking,
                // 六个角色定位 / 军师字段必须一起写回，否则每次自动保存都会抹掉既有配置；
                // 类型为空时落陪伴，保证「不选类型直接退出」自动按陪伴创建。
                personaKind = savedPersonaKind,
                moodEnabled = moodEnabled,
                relationEnabled = relationEnabled,
                // 陪伴模式默认开、关系锁定默认关；两者都只写在角色档案里，仅陪伴类型生效。
                companionMode = companionMode,
                relationLocked = relationLocked,
                advisorScene = advisorScene.trim(),
                advisorTone = advisorTone,
                advisorProfile = advisorProfile,
            )
            val payload = json.encodeToString(PersonalityDraft.serializer(), draft)
            val current = existing
            val created = current == null
            // 总开关关闭时把三项写成 -1（跟随服务）；打开时用界面上的具体值
            val savedTemp = if (aiOverrideEnabled) {
                aiTemperature.coerceIn(0.0, OpenAiCompatibleClient.MAX_TEMPERATURE)
            } else {
                -1.0
            }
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

        /** 军师场景预设档；不属于预设的非空场景一律归为「自定义」并原样落库。 */
        val advisorScenePresets: List<String> = listOf("回老板", "回情侣", "回 HR", "谈判")

        /** 场景芯片里的自定义档标签（与预设档互斥）。 */
        const val ADVISOR_SCENE_CUSTOM = "自定义"

        /** 军师语气预设档；留空表示不指定语气。 */
        val advisorTones: List<String> = listOf("稳妥", "高情商", "直率", "有边界感")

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
