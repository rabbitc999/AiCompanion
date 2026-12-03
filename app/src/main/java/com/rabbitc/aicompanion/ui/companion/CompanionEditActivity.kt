package com.rabbitc.aicompanion.ui.companion

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import android.view.View
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.rabbitc.aicompanion.core.relation.AffinityTier
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import android.widget.LinearLayout
import com.rabbitc.aicompanion.ui.avatar.Gender
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AiProviderEntity
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import com.rabbitc.aicompanion.databinding.ActivityCompanionEditBinding
import com.rabbitc.aicompanion.databinding.ItemSliderBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.avatar.AvatarPresets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * 角色创建 / 编辑页。
 *
 * 这是一个长表单（基础信息 + 四类性格标签 + 六个强度滑块 + 文字扮演长文本 + 预览 + 绑定服务），
 * 放在独立 Activity 里整屏滚动，标题栏常驻「保存」，比塞进固定高度弹窗可读性好得多。
 * 保存后直接写库，列表页由 Room 的 Flow 自动刷新，无需回调。
 */
class CompanionEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCompanionEditBinding
    private lateinit var db: AppDatabase
    private val json = Json

    /** 0 表示新建。 */
    private var companionId = 0L
    private var existing: CompanionEntity? = null

    private val styles = mutableSetOf<String>()
    private val dynamics = mutableSetOf<String>()
    private val emotions = mutableSetOf<String>()
    private val expressions = mutableSetOf<String>()
    private val sliders = mutableMapOf<String, Int>()

    /** 关系档案：类型 + 好感度 + 扮演资料。保存时写进 personalityJson。 */
    private var relation: RelationProfile = RelationProfile()
    private var relationLocked: Boolean = false
    private var providerId: Long = 0L
    private var longDoc: String = ""

    /** 选中的头像预设下标；null 表示交给角色 id 自动分配。 */
    private var avatarRef: String? = null
    /** 角色性别。只影响自称/称呼与默认头像组，不影响可选的关系类型。 */
    private var gender: Gender = Gender.OTHER

    private var providers: List<AiProviderEntity> = emptyList()

    /** 上传形象图：裁成正方形存进私有目录，avatarUri 记 file: 路径。 */
    private val avatarPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ref = withContext(Dispatchers.IO) { AvatarLoader.save(this@CompanionEditActivity, uri) }
            if (ref == null) {
                Toast.makeText(this@CompanionEditActivity, "这张图片读取失败，换一张试试", Toast.LENGTH_SHORT).show()
            } else {
                avatarRef = ref
                renderAvatarSelection()
            }
        }
    }

    private val docPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                }.getOrNull().orEmpty()
            }
            longDoc = text.take(CompanionsViewModel.LONG_DOC_LIMIT)
            renderDoc()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCompanionEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        db = AppDatabase.get(this)
        companionId = intent.getLongExtra(EXTRA_COMPANION_ID, 0L)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { save() }
        // 输入框是真源之一：用户改了它就同步回 longDoc。
        // 注意这里**不要** setText(longDoc)——onCreate 时角色还没加载，longDoc 必然是空串，
        // 真正的内容回填在 loadCompanion() 里做。
        binding.docInput.doAfterTextChanged { text ->
            val value = text?.toString().orEmpty()
            if (value != longDoc) {
                longDoc = value.take(CompanionsViewModel.LONG_DOC_LIMIT)
                renderDoc()
            }
        }
        binding.btnImportDoc.setOnClickListener { docPicker.launch(arrayOf("text/*", "application/json")) }
        binding.btnClearDoc.setOnClickListener {
            longDoc = ""
            binding.docInput.setText("")
            renderDoc()
        }
        binding.nameInput.doAfterTextChanged { updateSaveState() }

        CompanionsViewModel.SLIDERS.forEach { sliders[it] = 50 }
        buildSliders()
        fillGenders()
        buildAvatars()
        binding.title.text = if (companionId == 0L) "创建角色" else "编辑角色"
        updateSaveState()

        lifecycleScope.launch { load() }
    }

    /** 读取已有角色与可选服务，回填表单。 */
    private suspend fun load() {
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
            providerId = c.boundProviderId
            avatarRef = c.avatarUri
            val loaded = RelationCodec.read(c.personalityJson)
            gender = if (loaded.companionGender.isBlank()) {
                // 老数据没存性别：按头像预设猜一个，让头像组落在合理的一边
                Gender.fromAvatar(c.avatarUri)
            } else {
                Gender.fromKey(loaded.companionGender)
            }
            val p = PromptAssembler.parsePersonality(c.personalityJson)
            styles += p.styles
            dynamics += p.dynamics
            emotions += p.emotions
            expressions += p.expressions
            p.sliders.forEach { (k, v) ->
                sliders[if (k == "占有欲") "占有强度" else k] = v
            }
            longDoc = p.longDoc
            // 必须回填到输入框：docInput 在 onCreate 时被初始化成空串（那时还没加载角色），
            // 只赋值 longDoc 不改 UI，就会出现「已导入 203 字但框里什么都没有」。
            binding.docInput.setText(longDoc)
            binding.docInput.setSelection(binding.docInput.text?.length ?: 0)
            binding.customNote.setText(p.customNote)
        }

        buildChipGroups()
        applySliderValues()
        buildProviderChips()
        renderDoc()
        renderAvatarSelection()
        refresh()
        updateSaveState()
    }

    // ---------- 标签 ----------

    private fun buildChipGroups() {
        fillMulti(binding.styleGroup, CompanionsViewModel.STYLE_OPTIONS, styles)
        fillMulti(binding.dynamicsGroup, CompanionsViewModel.DYNAMICS_OPTIONS, dynamics)
        fillMulti(binding.emotionGroup, CompanionsViewModel.EMOTION_OPTIONS, emotions)
        fillMulti(binding.expressionGroup, CompanionsViewModel.EXPRESSION_OPTIONS, expressions)
        fillRelationKinds()
        binding.affinitySlider.value = relation.affinity.toFloat()
        renderAffinity()
        binding.affinitySlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                relation = relation.withAffinity(value.toInt())
                renderAffinity()
            }
        }
        binding.relationLockSwitch.isChecked = relationLocked
        binding.relationLockSwitch.setOnCheckedChangeListener { _, checked ->
            relationLocked = checked
        }
    }

    private fun fillMulti(group: ChipGroup, options: List<String>, checked: MutableSet<String>) {
        group.removeAllViews()
        options.forEach { option ->
            val chip = newChip(group, option)
            chip.isChecked = option in checked
            chip.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) checked += option else checked -= option
                refresh()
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
            val chip = newChip(binding.relationKindGroup, kind.label)
            chip.isChecked = kind == relation.kind
            chip.setOnClickListener {
                relation = relation.copy(kind = kind)
                // 单选：把同组其他的都取消
                for (i in 0 until binding.relationKindGroup.childCount) {
                    (binding.relationKindGroup.getChildAt(i) as? Chip)?.isChecked =
                        binding.relationKindGroup.getChildAt(i) === chip
                }
            }
            binding.relationKindGroup.addView(chip)
        }
    }

    /** 好感度数值 + 档位提示。 */
    private fun renderAffinity() {
        val tier = AffinityTier.of(relation.affinity)
        binding.affinityValue.text = "${relation.affinity} · ${tier.label}"
        binding.affinityValue.setTextColor(
            getColor(
                when (tier) {
                    AffinityTier.HOSTILE, AffinityTier.COLD -> R.color.qq_danger
                    AffinityTier.STRANGER -> R.color.qq_muted
                    else -> R.color.qq_blue_dark
                },
            ),
        )
    }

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
            }
            group.addView(chip)
        }
    }

    private fun newChip(group: ChipGroup, text: String): Chip {
        val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
        chip.id = View.generateViewId()
        chip.text = text
        return chip
    }

    // ---------- 滑块 ----------

    private fun buildSliders() {
        binding.sliderContainer.removeAllViews()
        CompanionsViewModel.SLIDERS.forEach { key ->
            val row = ItemSliderBinding.inflate(layoutInflater, binding.sliderContainer, false)
            row.label.text = key
            row.slider.addOnChangeListener { _, v, fromUser ->
                sliders[key] = v.toInt()
                row.value.text = v.toInt().toString()
                if (fromUser) refresh()
            }
            binding.sliderContainer.addView(row.root)
        }
    }

    private fun applySliderValues() {
        CompanionsViewModel.SLIDERS.forEachIndexed { index, key ->
            val row = binding.sliderContainer.getChildAt(index) ?: return@forEachIndexed
            val value = (sliders[key] ?: 50).coerceIn(0, 100)
            val slider = row.findViewById<com.google.android.material.slider.Slider>(R.id.slider)
            val label = row.findViewById<android.widget.TextView>(R.id.value)
            slider.value = value.toFloat()
            label.text = value.toString()
        }
    }

    // ---------- 绑定服务 ----------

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
            }
            binding.providerGroup.addView(chip)
        }
    }

    // ---------- 实时反馈 ----------

    private fun refresh() {
        val conflicts = CompanionsViewModel.personalityConflicts(
            styles = styles.toList(),
            dynamics = dynamics.toList(),
            emotions = emotions.toList(),
            expressions = expressions.toList(),
            sliders = sliders,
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

    private fun renderDoc() {
        binding.btnClearDoc.visibility = if (longDoc.isEmpty()) View.GONE else View.VISIBLE
        binding.docHint.text = if (longDoc.isEmpty()) {
            "未导入。可上传 txt / md / json 等文本文件作为角色小传、世界观或说话范本，" +
                "最长 ${CompanionsViewModel.LONG_DOC_LIMIT} 字，会随每次对话一起发送给 AI。"
        } else {
            "已导入 ${longDoc.length} 字（上限 ${CompanionsViewModel.LONG_DOC_LIMIT} 字），会随每次对话一起发送给 AI。"
        }
    }

    // ---------- 形象（按性别筛选的预设 + 上传） ----------

    /**
     * 当前展示的候选头像。性别只决定**先给你看哪一组**，不限制能选什么——
     * 用户想给男生角色用一张偏女性的头像也完全可以。
     */
    private fun visiblePresets(): List<AvatarPresets.Preset> =
        if (gender == Gender.OTHER) AvatarPresets.all else AvatarPresets.forGender(gender)

    private fun buildAvatars() {
        val row = binding.avatarRowList
        row.removeAllViews()
        val size = dp(52)
        val gap = dp(10)

        visiblePresets().forEach { preset ->
            val iv = com.google.android.material.imageview.ShapeableImageView(this)
            iv.layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = gap }
            iv.scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            iv.setShapeAppearanceModel(
                com.google.android.material.shape.ShapeAppearanceModel.builder(
                    this, R.style.ShapeAppearance_Metro_Avatar, 0,
                ).build(),
            )
            iv.setImageResource(preset.res)
            iv.contentDescription = "${preset.gender.label}性头像"
            iv.setOnClickListener {
                avatarRef = preset.key
                renderAvatarSelection()
            }
            row.addView(iv)
        }

        // 最后一格：上传自己的图片（沿用 FILE_PREFIX 那套）
        val upload = com.google.android.material.imageview.ShapeableImageView(this)
        upload.layoutParams = LinearLayout.LayoutParams(size, size)
        upload.scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        upload.setShapeAppearanceModel(
            com.google.android.material.shape.ShapeAppearanceModel.builder(
                this, R.style.ShapeAppearance_Metro_Avatar, 0,
            ).build(),
        )
        upload.contentDescription = "上传头像"
        upload.setOnClickListener {
            avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        row.addView(upload)

        renderAvatarSelection()
    }

    private fun renderAvatarSelection() {
        val row = binding.avatarRowList
        val stroke = (3f * resources.displayMetrics.density)
        val thin = 1f * resources.displayMetrics.density
        val blue = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(this, R.color.qq_blue))
        val line = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(this, R.color.qq_line))

        val presets = visiblePresets()
        presets.forEachIndexed { index, preset ->
            val view = row.getChildAt(index) as? com.google.android.material.imageview.ShapeableImageView
                ?: return@forEachIndexed
            val selected = avatarRef == preset.key
            view.strokeWidth = if (selected) stroke else 0f
            view.strokeColor = blue
            view.imageTintList = null
        }

        // 上传格是最后一个
        val uploadIndex = presets.size
        val upload = row.getChildAt(uploadIndex) as? com.google.android.material.imageview.ShapeableImageView
            ?: return
        val custom = avatarRef?.takeIf { it.startsWith(AvatarLoader.FILE_PREFIX) }
        val bitmap = AvatarLoader.customBitmap(custom)
        if (bitmap != null) {
            upload.setImageBitmap(bitmap)
            upload.imageTintList = null
        } else {
            upload.setImageResource(R.drawable.ic_add)
            upload.imageTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.qq_muted),
            )
        }
        upload.strokeWidth = if (custom != null) stroke else thin
        upload.strokeColor = if (custom != null) blue else line
    }

    /**
     * 性别芯片：和上面的关系类型、下面的互动风格同一套样式（[newChip]）。
     * 选中后重新铺一遍头像行（换推荐的组），已选的头像保持不变。
     */
    private fun fillGenders() {
        binding.genderGroup.removeAllViews()
        Gender.entries.forEach { g ->
            val chip = newChip(binding.genderGroup, g.label)
            chip.isChecked = g == gender
            chip.setOnClickListener {
                if (gender == g) return@setOnClickListener
                gender = g
                for (i in 0 until binding.genderGroup.childCount) {
                    (binding.genderGroup.getChildAt(i) as? Chip)?.isChecked =
                        binding.genderGroup.getChildAt(i) === chip
                }
                buildAvatars()
            }
            binding.genderGroup.addView(chip)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun updateSaveState() {
        binding.btnSave.isEnabled = binding.nameInput.text.isNotBlank()
        binding.btnSave.alpha = if (binding.btnSave.isEnabled) 1f else 0.35f
    }

    // ---------- 保存 ----------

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

    private fun save() {
        val name = binding.nameInput.text.toString().trim()
        if (name.isEmpty()) return

        val draft = PersonalityDraft(
            styles = styles.toList(),
            dynamics = dynamics.toList(),
            emotions = emotions.toList(),
            expressions = expressions.toList(),
            sliders = sliders.toMap(),
            customNote = binding.customNote.text.toString().trim(),
            longDoc = longDoc,
        )
        val payload = json.encodeToString(PersonalityDraft.serializer(), draft)

        lifecycleScope.launch {
            val current = existing
            val entity = if (current == null) {
                CompanionEntity(
                    name = name,
                    avatarUri = avatarRef,
                    personalityJson = RelationCodec.write(
                        payload,
                        relation.copy(companionGender = gender.name),
                    ),
                    relationshipStage = stageFromAffinity(relation.affinity),
                    boundProviderId = providerId,
                )
            } else {
                current.copy(
                    name = name,
                    avatarUri = avatarRef ?: current.avatarUri,
                    personalityJson = RelationCodec.write(
                        payload,
                        relation.copy(companionGender = gender.name),
                    ),
                    relationshipStage = stageFromAffinity(relation.affinity),
                    boundProviderId = providerId,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            db.companionDao().upsert(entity)
            // 新建角色时把 id 交给调用方（AI 群聊的「邀请成员」要靠它先把角色建出来才能拉进群）
            setResult(
                if (existing == null) RESULT_CREATED else RESULT_UPDATED,
                Intent().putExtra(EXTRA_COMPANION_ID, entity.id),
            )
            finish()
        }
    }

    companion object {
        private const val EXTRA_COMPANION_ID = "companion_id"

        /** 新建完成：回传新角色 id。 */
        const val RESULT_CREATED = RESULT_FIRST_USER + 1

        /** 编辑完成。 */
        const val RESULT_UPDATED = RESULT_FIRST_USER + 2

        /** 从返回的 Intent 里取角色 id（建群邀请成员页用）。 */
        fun companionIdFrom(data: Intent?): Long = data?.getLongExtra(EXTRA_COMPANION_ID, 0L) ?: 0L

        fun intent(context: Context, companionId: Long): Intent =
            Intent(context, CompanionEditActivity::class.java).putExtra(EXTRA_COMPANION_ID, companionId)
    }
}
