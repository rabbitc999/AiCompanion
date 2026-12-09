package com.rabbitc.aicompanion.ui.relation

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.chat.ChatDisplayPolicy
import com.rabbitc.aicompanion.core.relation.RelationPolicy
import com.rabbitc.aicompanion.core.data.db.setBool
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.RelationPointEntity
import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.mood.MoodCurve
import com.rabbitc.aicompanion.core.mood.MoodDynamics
import com.rabbitc.aicompanion.core.mood.MoodProfile
import com.rabbitc.aicompanion.core.mood.ProactivePolicy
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
 */
class RelationActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRelationBinding
    private val db by lazy { AppDatabase.get(applicationContext) }
    private var companionId: Long = 0
    private var companion: CompanionEntity? = null
    private var profile: RelationProfile = RelationProfile()

    private data class ScreenData(
        val companion: CompanionEntity?,
        val history: List<RelationPointEntity>,
        val locked: Boolean,
        val moodEvents: List<MoodEventEntity>,
        val moodEnabled: Boolean,
        val comfortEnabled: Boolean,
        val silenceEnabled: Boolean,
        val hideAffinityHints: Boolean,
        val hideMoodHints: Boolean,
        val showRelationKind: Boolean,
    )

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
                override fun onStartTrackingTouch(slider: com.google.android.material.slider.Slider) = Unit
                override fun onStopTrackingTouch(slider: com.google.android.material.slider.Slider) {
                    setAffinity(slider.value.toInt())
                }
            },
        )
        binding.affinitySlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) binding.affinityBig.text = value.toInt().toString()
        }
        binding.lockSwitch.setOnCheckedChangeListener { _, checked ->
            lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    db.appSettingsDao().setBool(RelationPolicy.KEY_LOCKED, checked)
                }
            }
        }
        bindSwitch(binding.moodSwitch, ProactivePolicy.KEY_MOOD_ENABLED, ProactivePolicy.DEFAULT_MOOD)
        bindSwitch(binding.comfortSwitch, ProactivePolicy.KEY_COMFORT_ENABLED, ProactivePolicy.DEFAULT_COMFORT)
        bindSwitch(binding.silenceSwitch, ProactivePolicy.KEY_SILENCE_ENABLED, ProactivePolicy.DEFAULT_SILENCE)
        bindSwitch(
            binding.hideAffinityHintsSwitch,
            ChatDisplayPolicy.KEY_HIDE_AFFINITY_HINTS,
            ChatDisplayPolicy.DEFAULT_HIDE_AFFINITY_HINTS,
        )
        bindSwitch(
            binding.hideMoodHintsSwitch,
            ChatDisplayPolicy.KEY_HIDE_MOOD_HINTS,
            ChatDisplayPolicy.DEFAULT_HIDE_MOOD_HINTS,
        )
        bindSwitch(
            binding.showRelationKindSwitch,
            ChatDisplayPolicy.KEY_SHOW_RELATION_KIND,
            ChatDisplayPolicy.DEFAULT_SHOW_RELATION_KIND,
        )
        load()
    }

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

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                ScreenData(
                    companion = db.companionDao().getById(companionId),
                    history = db.relationPointDao().getByCompanion(companionId),
                    locked = db.appSettingsDao().getBool(RelationPolicy.KEY_LOCKED, false),
                    moodEvents = db.moodEventDao().getByCompanion(companionId),
                    moodEnabled = db.appSettingsDao().getBool(
                        ProactivePolicy.KEY_MOOD_ENABLED, ProactivePolicy.DEFAULT_MOOD,
                    ),
                    comfortEnabled = db.appSettingsDao().getBool(
                        ProactivePolicy.KEY_COMFORT_ENABLED, ProactivePolicy.DEFAULT_COMFORT,
                    ),
                    silenceEnabled = db.appSettingsDao().getBool(
                        ProactivePolicy.KEY_SILENCE_ENABLED, ProactivePolicy.DEFAULT_SILENCE,
                    ),
                    hideAffinityHints = db.appSettingsDao().getBool(
                        ChatDisplayPolicy.KEY_HIDE_AFFINITY_HINTS,
                        ChatDisplayPolicy.DEFAULT_HIDE_AFFINITY_HINTS,
                    ),
                    hideMoodHints = db.appSettingsDao().getBool(
                        ChatDisplayPolicy.KEY_HIDE_MOOD_HINTS,
                        ChatDisplayPolicy.DEFAULT_HIDE_MOOD_HINTS,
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
            render(c, data.history, data.locked, data)
        }
    }

    private fun render(
        c: CompanionEntity,
        history: List<RelationPointEntity>,
        locked: Boolean,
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
        binding.relationSummary.text = profile.kind.label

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

        renderMood(c, data.moodEvents, data.moodEnabled)
        renderKinds()
        renderGenders()
        binding.lockSwitch.isChecked = locked
        binding.moodSwitch.isChecked = data.moodEnabled
        binding.comfortSwitch.isChecked = data.comfortEnabled
        binding.silenceSwitch.isChecked = data.silenceEnabled
        binding.hideAffinityHintsSwitch.isChecked = data.hideAffinityHints
        binding.hideMoodHintsSwitch.isChecked = data.hideMoodHints
        binding.showRelationKindSwitch.isChecked = data.showRelationKind

        renderHistory(history)
    }

    /** 情绪曲线只画最近 24 小时；文案只给档位和原因，不给小数。 */
    private fun renderMood(c: CompanionEntity, events: List<MoodEventEntity>, enabled: Boolean) {
        if (!enabled) {
            binding.moodCurve.isVisible = false
            binding.moodCurveEmpty.isVisible = true
            return
        }
        val now = System.currentTimeMillis()
        val profile = MoodProfile.from(c.personalityJson)
        val curve = MoodCurve.from(events, profile, now)
        binding.moodCurve.setData(curve)
        binding.moodCurve.isVisible = !curve.isEmpty
        binding.moodCurveEmpty.isVisible = curve.isEmpty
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
            chip.text = kind.label
            chip.isChecked = kind == profile.kind
            chip.setOnClickListener {
                if (kind == profile.kind) return@setOnClickListener
                // 单选：把同组其他芯片取消
                for (i in 0 until group.childCount) {
                    (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                }
                changeKind(kind)
            }
            group.addView(chip)
        }
    }

    /**
     * 性别芯片：男 / 女 / 自定义 / 秘密。走 `chip_qq` 那套样式，和关系类型、互动风格一致。
     * 性别**不影响能选哪些关系类型**——它只决定自称和称呼。
     *
     * 和角色编辑页共用 [GenderPicker]：点「自定义」弹输入框，确认后写回档案。
     */
    private fun renderGenders() {
        GenderPicker.bind(
            activity = this,
            group = binding.genderGroup,
            current = profile.companionGender,
            makeChip = { label ->
                (layoutInflater.inflate(R.layout.chip_qq, binding.genderGroup, false) as Chip)
                    .apply {
                        id = View.generateViewId()
                        text = label
                    }
            },
            onPicked = { value -> changeGender(value) },
        )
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
    private fun changeKind(kind: RelationKind) {
        val c = companion ?: return
        val old = profile.kind
        profile = profile.copy(kind = kind)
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
                val updated = actual.copy(kind = kind)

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
                        note = "关系改为「${kind.label}」（原「${old.label}」）",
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
                        note = "手动调整（滑杆）",
                    ),
                )
                true
            }
            if (changed) load()
        }
    }

    private fun stageFromAffinity(value: Int): String = when (AffinityTier.of(value)) {
        AffinityTier.HOSTILE, AffinityTier.COLD, AffinityTier.STRANGER -> "初识"
        AffinityTier.ACQUAINTED, AffinityTier.CLOSE -> "熟悉"
        AffinityTier.INTIMATE -> "亲密"
        AffinityTier.DEVOTED -> "稳定"
    }

    private fun renderHistory(history: List<RelationPointEntity>) {
        val box = binding.historyList
        box.removeAllViews()
        val recent = history.sortedByDescending { it.at }.take(8)
        binding.historyEmpty.isVisible = recent.isEmpty()
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        recent.forEach { p ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val time = TextView(this).apply {
                text = fmt.format(Date(p.at))
                textSize = 12f
                setTextColor(getColor(R.color.qq_muted))
                layoutParams = LinearLayout.LayoutParams(dp(96), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            val note = TextView(this).apply {
                text = p.note.ifBlank { if (p.delta == 0) "关系变化" else "好感度变化" }
                textSize = 12f
                setTextColor(getColor(R.color.qq_text))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val value = TextView(this).apply {
                val sign = if (p.delta > 0) "+" else ""
                text = if (p.delta != 0) "$sign${p.delta} → ${p.value}" else "→ ${p.value}"
                textSize = 12f
                setTextColor(
                    when {
                        p.delta > 0 -> ThemeStyle.color(this@RelationActivity, R.attr.mcAccentDeep)
                        p.delta < 0 -> getColor(R.color.qq_danger)
                        else -> getColor(R.color.qq_muted)
                    },
                )
            }
            row.addView(time)
            row.addView(note)
            row.addView(value)
            box.addView(row)
        }
        if (recent.isEmpty()) box.isVisible = false else box.isVisible = true
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_COMPANION_ID = "companion_id"

        fun intent(context: Context, companionId: Long): Intent =
            Intent(context, RelationActivity::class.java).putExtra(EXTRA_COMPANION_ID, companionId)
    }
}
