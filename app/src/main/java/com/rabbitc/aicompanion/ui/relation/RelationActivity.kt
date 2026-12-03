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
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.relation.RelationPolicy
import com.rabbitc.aicompanion.core.data.db.setBool
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.RelationPointEntity
import com.rabbitc.aicompanion.core.relation.Affinity
import com.rabbitc.aicompanion.core.relation.AffinityCurve
import com.rabbitc.aicompanion.core.relation.AffinityPoint
import com.rabbitc.aicompanion.core.relation.AffinityTier
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.databinding.ActivityRelationBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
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
 * - 手动加减好感度（±5，和 AI 一轮能改的量级一致，不给人作弊的空间）。
 *
 * **锁定开关**是这个功能的安全阀：打开后 AI 就改不动了（规则在 `RelationRules.apply`）。
 */
class RelationActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRelationBinding
    private val db by lazy { AppDatabase.get(applicationContext) }
    private var companionId: Long = 0
    private var companion: CompanionEntity? = null
    private var profile: RelationProfile = RelationProfile()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRelationBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        companionId = intent.getLongExtra(EXTRA_COMPANION_ID, 0L)
        if (companionId <= 0) {
            finish()
            return
        }
        binding.btnBack.setOnClickListener { finish() }

        binding.btnPlus.setOnClickListener { manualAdjust(+Affinity.MAX_STEP) }
        binding.btnMinus.setOnClickListener { manualAdjust(-Affinity.MAX_STEP) }
        binding.lockSwitch.setOnCheckedChangeListener { _, checked ->
            lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    db.appSettingsDao().setBool(RelationPolicy.KEY_LOCKED, checked)
                }
            }
        }
        load()
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        lifecycleScope.launch {
            val data: Triple<CompanionEntity?, List<RelationPointEntity>, Boolean> =
                withContext(Dispatchers.IO) {
                val c = db.companionDao().getById(companionId)
                val history = db.relationPointDao().getByCompanion(companionId)
                val locked = db.appSettingsDao().getBool(RelationPolicy.KEY_LOCKED, false)
                Triple(c, history, locked)
            }
            val (c, history, locked) = data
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
            render(c, history, locked)
        }
    }

    private fun render(c: CompanionEntity, history: List<RelationPointEntity>, locked: Boolean) {
        binding.title.text = "${c.name} · 关系"
        binding.name.text = c.name
        AvatarLoader.bind(binding.avatar, c.id, c.avatarUri)

        val tier = AffinityTier.of(profile.affinity)
        binding.affinityBig.text = profile.affinity.toString()
        binding.affinityBig.setTextColor(
            getColor(
                when (tier) {
                    AffinityTier.HOSTILE, AffinityTier.COLD -> R.color.qq_danger
                    AffinityTier.STRANGER -> R.color.qq_muted
                    else -> R.color.qq_blue_dark
                },
            ),
        )
        binding.relationSummary.text = "${profile.kind.label} · ${tier.label}"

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
        binding.curveStats.text = if (curve.isEmpty) {
            ""
        } else {
            val net = curve.netChange
            val peak = curve.peak?.value ?: profile.affinity
            val trough = curve.trough?.value ?: profile.affinity
            "净变化 ${if (net >= 0) "+" else ""}$net · 最高 $peak · 最低 $trough · 共 ${history.size} 次变化"
        }

        renderKinds()
        binding.lockSwitch.isChecked = locked

        renderHistory(history)
    }

    private fun renderKinds() {
        val group: ChipGroup = binding.kindGroup
        group.removeAllViews()
        RelationKind.entries.forEach { kind ->
            val chip = Chip(this)
            chip.text = kind.label
            chip.isCheckable = true
            chip.isChecked = kind == profile.kind
            chip.setChipBackgroundColorResource(R.color.qq_blue_soft)
            chip.isChipIconVisible = false
            chip.setOnClickListener {
                if (kind == profile.kind) return@setOnClickListener
                changeKind(kind)
            }
            group.addView(chip)
        }
    }

    /**
     * 用户改类型：**不受 AI 那套跨度限制**（那是防 AI 乱来的，用户自己说了算），
     * 但会记一笔历史，这样曲线和「最近的变化」里能看出来是什么时候改的。
     */
    private fun changeKind(kind: RelationKind) {
        val c = companion ?: return
        val old = profile.kind
        profile = profile.copy(kind = kind)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                db.companionDao().upsert(
                    c.copy(
                        personalityJson = RelationCodec.write(c.personalityJson, profile),
                        relationshipStage = stageFromAffinity(profile.affinity),
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                db.relationPointDao().insert(
                    RelationPointEntity(
                        companionId = companionId,
                        value = profile.affinity,
                        delta = 0,
                        note = "关系改为「${kind.label}」（原「${old.label}」）",
                    ),
                )
            }
            load()
        }
    }

    private fun manualAdjust(delta: Int) {
        val c = companion ?: return
        val before = profile.affinity
        profile = profile.withAffinity(before + delta)
        val actual = profile.affinity - before
        if (actual == 0) return
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                db.companionDao().upsert(
                    c.copy(
                        personalityJson = RelationCodec.write(c.personalityJson, profile),
                        relationshipStage = stageFromAffinity(profile.affinity),
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                db.relationPointDao().insert(
                    RelationPointEntity(
                        companionId = companionId,
                        value = profile.affinity,
                        delta = actual,
                        note = "手动调整",
                    ),
                )
            }
            load()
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
                    getColor(
                        when {
                            p.delta > 0 -> R.color.qq_blue_dark
                            p.delta < 0 -> R.color.qq_danger
                            else -> R.color.qq_muted
                        },
                    ),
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
