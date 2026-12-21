package com.rabbitc.aicompanion.ui.relation

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.chat.ChatDisplayPolicy
import com.rabbitc.aicompanion.core.relation.RelationPolicy
import com.rabbitc.aicompanion.core.data.db.setBool
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.RelationPointEntity
import com.rabbitc.aicompanion.core.relation.AffinityCurve
import com.rabbitc.aicompanion.core.relation.AffinityPoint
import com.rabbitc.aicompanion.core.relation.AffinityTier
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.databinding.ActivityRelationBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.avatar.GenderPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 关系页：关系档案 + 好感度曲线。
 *
 * 两条「用户能改」的路径都在这儿：
 * - 改关系类型（芯片）；
 * - 拖滑杆改好感度（-100~100，松手才落库），每次都写一条关系历史，曲线能看出是谁改的。
 *
 * **锁定开关**是这个功能的安全阀：打开后 AI 就改不动了（规则在 `RelationRules.apply`）。
 * 手动改这两项会先弹提醒——改的只是现在的设定，旧记忆和关系历史不会跟着变，
 * 跨度太大 AI 说话会前后矛盾；勾了「不再提示」后走全局设置键跳过。
 */
class RelationActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRelationBinding
    private val db by lazy { AppDatabase.get(applicationContext) }
    private var companionId: Long = 0
    private var companion: CompanionEntity? = null
    private var profile: RelationProfile = RelationProfile()

    /**
     * ScreenData 类。
     */
    private data class ScreenData(
        val companion: CompanionEntity?,
        val history: List<RelationPointEntity>,
        val locked: Boolean,
        val hideAffinityHints: Boolean,
        val showRelationKind: Boolean,
    )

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
        binding = ActivityRelationBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        companionId = intent.getLongExtra(EXTRA_COMPANION_ID, 0L)
        if (companionId <= 0) {
            // 没有角色 id：说清楚再退，别留一片空白页让人不知道发生了什么
            android.widget.Toast.makeText(this, "没有指定角色", android.widget.Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        // 返回：按钮本身 + **整个顶栏的空白区**都能点。
        // 之前只有那个 40dp 的小图标能点，用户抱怨「进得来出不去」——
        // 小图标在窄屏上很容易点偏，而点偏时页面毫无反应，看起来就像卡死了。
        binding.btnBack.setOnClickListener { finish() }
        binding.headBar.setOnClickListener { finish() }
        // 顶栏是个横向 LinearLayout，点标题文字也要能返回（默认文字不消费点击事件，会落到父容器）
        binding.title.isClickable = false

        // 滑杆：拖动时只更新旁边的数字，松手才落库 + 记一笔历史，避免拖动途中写一堆记录
        binding.affinitySlider.addOnSliderTouchListener(
            object : com.google.android.material.slider.Slider.OnSliderTouchListener {
                /**
                 * 开始拖动滑杆。
                 *
                 * @param slider slider
                 */
                override fun onStartTrackingTouch(slider: com.google.android.material.slider.Slider) = Unit
                /**
                 * 停止拖动滑杆时提交结果。
                 *
                 * @param slider slider
                 */
                override fun onStopTrackingTouch(slider: com.google.android.material.slider.Slider) {
                    val target = slider.value.toInt()
                    if (target == profile.affinity) return
                    guardManualChange(
                        action = { setAffinity(target) },
                        // 取消时把滑杆和数字滚回库里的值，别让人以为已经改成了
                        onCancel = {
                            slider.value = profile.affinity.toFloat()
                            binding.affinityBig.text = profile.affinity.toString()
                        },
                    )
                }
            },
        )
        binding.affinitySlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) binding.affinityBig.text = value.toInt().toString()
        }
        load()
    }

    /**
     * 绑定Switch。
     *
     * @param view 目标视图
     * @param key 键
     * @param default default
     */
    private fun bindSwitch(
        view: com.google.android.material.materialswitch.MaterialSwitch,
        key: String,
        default: Boolean,
    ) {
        view.setOnCheckedChangeListener { _, checked ->
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { db.appSettingsDao().setBool(key, checked) }
            }
        }
    }

    /**
     * 手动改关系 / 好感度前的提醒。
     *
     * 这里改的只是「现在的设定」，聊天记忆和关系历史不会跟着改：直接把仇人改成情侣，
     * Ta 仍按旧账说话，输出就会前后矛盾。用户坚持要改时照改（用户说了算），但先把后果讲清楚。
     * 「不再提示」和锁定关系一样是全局开关，存在 app_settings。
     *
     * @param onCancel 取消时回滚视觉（滑杆 / 芯片），避免出现「看着改了其实没存」。
     */
    private fun guardManualChange(action: () -> Unit, onCancel: () -> Unit = {}) {
        lifecycleScope.launch {
            val hidden = withContext(Dispatchers.IO) {
                db.appSettingsDao().getBool(KEY_MANUAL_CHANGE_WARNING_HIDDEN, false)
            }
            if (hidden) {
                action()
                return@launch
            }
            val pad = (20 * resources.displayMetrics.density).toInt()
            val noMore = CheckBox(this@RelationActivity).apply {
                text = "不再提示"
                textSize = 14f
                setTextColor(ContextCompat.getColor(context, R.color.qq_text))
            }
            val box = FrameLayout(this@RelationActivity).apply {
                setPadding(pad, pad / 4, pad, 0)
                addView(
                    noMore,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            MaterialAlertDialogBuilder(this@RelationActivity, R.style.Theme_Companion_Dialog)
                .setTitle("要手动改关系了？")
                .setMessage(
                    "这里改的是现在的设定，Ta 的记忆和关系记录还留在原处。" +
                        "比如把仇人改成情侣，Ta 可能还按旧账跟你拌嘴，说出来的话就对不上。\n\n" +
                        "想让关系自然转过来，就在聊天里慢慢推动；这里更适合修正写错的地方。",
                )
                .setView(box)
                .setPositiveButton("继续改") { _, _ ->
                    if (noMore.isChecked) {
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) {
                                db.appSettingsDao().setBool(KEY_MANUAL_CHANGE_WARNING_HIDDEN, true)
                            }
                        }
                    }
                    action()
                }
                .setNegativeButton("先不改") { _, _ -> onCancel() }
                .show()
        }
    }

    /**
     * 页面重新回到前台时刷新数据或状态。
     * 回到前台时数据可能已被其他页面改动，需重新读取。
     */
    override fun onResume() {
        super.onResume()
        load()
    }

    /**
     * 从数据源加载数据。
     */
    private fun load() {
        lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                ScreenData(
                    companion = db.companionDao().getById(companionId),
                    history = db.relationPointDao().getByCompanion(companionId),
                    locked = db.appSettingsDao().getBool(RelationPolicy.KEY_LOCKED, false),
                    hideAffinityHints = db.appSettingsDao().getBool(
                        ChatDisplayPolicy.KEY_HIDE_AFFINITY_HINTS,
                        ChatDisplayPolicy.DEFAULT_HIDE_AFFINITY_HINTS,
                    ),
                    showRelationKind = db.appSettingsDao().getBool(
                        ChatDisplayPolicy.KEY_SHOW_RELATION_KIND,
                        ChatDisplayPolicy.DEFAULT_SHOW_RELATION_KIND,
                    ),
                )
            }
            val c = data.companion
            if (c == null) {
                finish()
                return@launch
            }
            companion = c
            profile = RelationCodec.read(c.personalityJson).let { read ->
                if (c.personalityJson.contains("\"${RelationProfile.KEY_KIND}\"")) {
                    read
                } else {
                    RelationCodec.legacyStageFrom(c.relationshipStage)
                }
            }
            render(c, data.history, data)
        }
    }

    /**
     * 根据当前状态刷新界面。
     * 状态集中渲染，避免多处零散更新导致不一致。
     *
     * @param c c
     * @param history history
     * @param data data
     */
    private fun render(
        c: CompanionEntity,
        history: List<RelationPointEntity>,
        data: ScreenData,
    ) {
        binding.title.text = "关系与好感度"
        binding.name.text = c.name
        AvatarLoader.bind(binding.avatar, c.id, c.avatarUri)

        val tier = AffinityTier.of(profile.affinity)
        // 程序回填的 fromUser=false，change 监听不会把它当成用户拖动再记一笔
        binding.affinitySlider.value = profile.affinity.toFloat()
        binding.affinityBig.text = profile.affinity.toString()
        binding.affinityBig.setTextColor(
            when (tier) {
                AffinityTier.HOSTILE, AffinityTier.COLD -> getColor(R.color.qq_danger)
                AffinityTier.STRANGER -> getColor(R.color.qq_muted)
                else -> ThemeStyle.color(this, R.attr.mcAccentDeep)
            },
        )
        // 只显示关系类型；好感度档位（陌生人/熟悉/亲近…）不跟在后面重复显示。
        // 数值本身已经在下面的 affinityBig 和滑杆上体现了，不必再用一句话说一遍。
        binding.relationSummary.text = profile.displayKindLabel

        // 曲线
        val curve = AffinityCurve.from(
            history.map {
                AffinityPoint(at = it.at, value = it.value, delta = it.delta, note = it.note)
            },
            current = profile.affinity,
        )
        binding.curve.setData(curve)
        binding.curve.isVisible = !curve.isEmpty
        binding.curveEmpty.isVisible = curve.isEmpty

        renderKinds()
    }

    /**
     * 关系类型芯片。走 `chip_qq` 那套样式（和角色编辑页、互动风格一致），
     * 不要手工 `Chip(this)` + `setChipBackgroundColorResource`——那样画出来不一样。
     */
    private fun renderKinds() {
        val group: ChipGroup = binding.kindGroup
        group.removeAllViews()
        RelationKind.entries.forEach { kind ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
            chip.id = View.generateViewId()
            // 自定义关系直接显示用户填的字，没填过才显示「自定义」
            chip.text = if (kind == RelationKind.CUSTOM) {
                profile.customLabel.ifBlank { kind.label }
            } else {
                kind.label
            }
            chip.isChecked = kind == profile.kind
            chip.setOnClickListener {
                if (kind == RelationKind.CUSTOM) {
                    askCustomKind(group, chip)
                } else {
                    if (kind == profile.kind) return@setOnClickListener
                    guardManualChange(
                        action = {
                            // 确认后才切选中态：点「先不改」时芯片不该看起来已经换了
                            for (i in 0 until group.childCount) {
                                (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                            }
                            changeKind(kind)
                        },
                    )
                }
            }
            group.addView(chip)
        }
    }

    /**
     * 自定义关系：弹输入框让用户写称谓（如「师徒」「笔友」）。
     *
     * 和自定义性别同一套口径：填过就预填出来方便改；留空确认不动当前设定；
     * 最多 [RelationKind.CUSTOM_MAX] 个字，因为这段要进 prompt 按 token 花钱。
     */
    private fun askCustomKind(group: ChipGroup, chip: Chip) {
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val input = android.widget.EditText(this).apply {
            hint = "比如：师徒、笔友、网友"
            setText(profile.customLabel)
            setSelection(text.length)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            filters = arrayOf(android.text.InputFilter.LengthFilter(RelationKind.CUSTOM_MAX))
            setSingleLine(true)
        }
        val box = FrameLayout(this).apply {
            setPadding(pad, pad / 4, pad, 0)
            addView(
                input,
                FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("自定义关系")
            .setMessage(
                "写几个字说明你们是什么关系，最多 ${RelationKind.CUSTOM_MAX} 个字。" +
                    "选定后 Ta 会按这个关系说话，AI 不会自己改掉它；好感度仍会正常变化。",
            )
            .setView(box)
            .setPositiveButton("好") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) {
                    android.widget.Toast.makeText(this, "没填内容，按原来的设置", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    guardManualChange(
                        action = {
                            // 自定义关系是用户独占的称谓，点了确认再走风险提醒再落库
                            for (i in 0 until group.childCount) {
                                (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                            }
                            changeKind(RelationKind.CUSTOM, text)
                        },
                    )
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 改性别：只改 `companionGender`，关系类型和好感度一律不动
     * （和 changeKind 同一个原则：一次只改用户明确点的那一项）。
     *
     * 传进来的是**要落库的那串值**（`MALE` / `CUSTOM:非二元`），不是枚举——
     * 自定义性别只有这一种存法，多存一个字段反而会和枚举名对不上。
     */
    private fun changeGender(value: String) {
        val c = companion ?: return
        profile = profile.copy(companionGender = value)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                val fresh = db.companionDao().getById(companionId) ?: c
                val actual = if (fresh.personalityJson.contains("\"${RelationProfile.KEY_KIND}\"")) {
                    RelationCodec.read(fresh.personalityJson)
                } else {
                    profile
                }
                db.companionDao().upsert(
                    fresh.copy(
                        personalityJson = RelationCodec.write(
                            fresh.personalityJson,
                            actual.copy(companionGender = value),
                        ),
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
            load()
        }
    }

    /**
     * 用户改类型：**不受 AI 那套跨度限制**（那是防 AI 乱来的，用户自己说了算），
     * 但会记一笔历史，这样曲线和「最近的变化」里能看出来是什么时候改的。
     *
     * **只改类型，绝不碰好感度。**
     *
     * 这里有个必须防的坑：老角色（personalityJson 里还没有关系档案）载入时，
     * `profile` 是按 `legacyStageFrom(stage)` **推导**出来的——好感度是映射出来的
     * 默认值（85/70/45/30），不是用户真实持有的值。如果照抄这个 profile 写回去，
     * 用户只是点了一下关系类型，好感度就被「重置成预设值」了。
     *
     * 所以这里显式以**当前库里的实际档案**为基准，只替换 kind。
     */
    private fun changeKind(kind: RelationKind, customLabel: String = "") {
        val c = companion ?: return
        val oldLabel = profile.displayKindLabel
        val newLabel = if (kind == RelationKind.CUSTOM) {
            customLabel.ifBlank { RelationKind.CUSTOM.label }
        } else {
            kind.label
        }
        profile = profile.copy(kind = kind, customLabel = customLabel)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                // 重新读一次库：用**真实**的档案当基准，而不是 UI 里那份可能来自推导的 profile
                val fresh = db.companionDao().getById(companionId) ?: c
                val actual = if (fresh.personalityJson.contains("\"${RelationProfile.KEY_KIND}\"")) {
                    RelationCodec.read(fresh.personalityJson)
                } else {
                    // 老数据：先把推导值**固化落库一次**，之后它才算真实值
                    profile
                }
                // 只换类型，其余字段（好感度 / 扮演资料 / 性别）原样保留
                val updated = actual.copy(
                    kind = kind,
                    customLabel = if (kind == RelationKind.CUSTOM) customLabel else "",
                )

                db.companionDao().upsert(
                    fresh.copy(
                        personalityJson = RelationCodec.write(fresh.personalityJson, updated),
                        // 阶段字段跟好感度走，别跟类型走
                        relationshipStage = stageFromAffinity(updated.affinity),
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                db.relationPointDao().insert(
                    RelationPointEntity(
                        companionId = companionId,
                        value = updated.affinity,
                        delta = 0,
                        note = "关系改为「$newLabel」（原「$oldLabel」）",
                    ),
                )
            }
            load()
        }
    }

    /**
     * 用户拖滑杆改好感度：落到 [target]，并记一条历史。
     *
     * 和改类型同理——老角色的 [profile] 可能是推导值，不能直接照抄写回，
     * 所以以库里的真实档案为基准，只替换 affinity。
     * 没变化（拖回原位）时不记历史，避免曲线里堆一串 0 增量。
     */
    private fun setAffinity(target: Int) {
        val c = companion ?: return
        lifecycleScope.launch {
            val changed = withContext(Dispatchers.IO) {
                val fresh = db.companionDao().getById(companionId) ?: c
                val actualProfile = if (fresh.personalityJson.contains("\"${RelationProfile.KEY_KIND}\"")) {
                    RelationCodec.read(fresh.personalityJson)
                } else {
                    RelationCodec.legacyStageFrom(fresh.relationshipStage)
                }
                val before = actualProfile.affinity
                val updated = actualProfile.withAffinity(target)
                val delta = updated.affinity - before
                if (delta == 0) return@withContext false
                db.companionDao().upsert(
                    fresh.copy(
                        personalityJson = RelationCodec.write(fresh.personalityJson, updated),
                        relationshipStage = stageFromAffinity(updated.affinity),
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                db.relationPointDao().insert(
                    RelationPointEntity(
                        companionId = companionId,
                        value = updated.affinity,
                        delta = delta,
                        note = "手动调整",
                    ),
                )
                true
            }
            if (changed) load()
        }
    }

    /**
     * stageFrom好感相关处理。
     *
     * @param value 值
     * @return String 类型结果
     */
    private fun stageFromAffinity(value: Int): String = when (AffinityTier.of(value)) {
        AffinityTier.HOSTILE, AffinityTier.COLD, AffinityTier.STRANGER -> "初识"
        AffinityTier.ACQUAINTED, AffinityTier.CLOSE -> "熟悉"
        AffinityTier.INTIMATE -> "亲密"
        AffinityTier.DEVOTED -> "稳定"
    }

    /**
     * dp 转 px。
     * 布局代码里需按屏幕密度换算。
     *
     * @param v v
     * @return Int 类型结果
     */
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_COMPANION_ID = "companion_id"
        /** 手动改关系 / 好感度的提醒开关：勾一次「不再提示」，之后所有角色都直接改。 */
        private const val KEY_MANUAL_CHANGE_WARNING_HIDDEN = "relation_manual_change_warning_hidden"

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param companionId 角色标识
         * @return Intent 类型结果
         */
        fun intent(context: Context, companionId: Long): Intent =
            Intent(context, RelationActivity::class.java).putExtra(EXTRA_COMPANION_ID, companionId)
    }
}
