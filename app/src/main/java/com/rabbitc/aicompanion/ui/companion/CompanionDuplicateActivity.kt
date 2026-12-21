package com.rabbitc.aicompanion.ui.companion

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.companion.CompanionDuplicator
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.relation.AffinityTier
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityCompanionDuplicateBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 复制角色独立页。
 *
 * 从聊天设置「复制这个角色」进来：名字 / 关系类型 / 好感度默认继承原角色，都能在这里改；
 * 「复制记忆」总开关决定要不要整包带走聊天记忆、画像、关系历史（聊天消息永远不带）。
 *
 * 之所以不做成弹窗：要填的东西不少（输入 + 滑杆 + 芯片 + 开关），一屏滚动比弹窗好操作；
 * 而且这页是「复制前最后一次编辑机会」，保存即落库，不设二次确认。
 */
class CompanionDuplicateActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCompanionDuplicateBinding
    private lateinit var db: AppDatabase

    private val companionId: Long by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }
    private var source: CompanionEntity? = null
    private var profile: RelationProfile = RelationProfile()
    private var saving = false

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityCompanionDuplicateBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)

        MetroInsets.padHead(binding.headBar)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, maxOf(bars.bottom, ime))
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { save() }

        binding.affinitySlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) binding.affinityBig.text = value.toInt().toString()
        }

        load()
    }

    /**
     * 从数据源加载数据。
     */
    private fun load() {
        lifecycleScope.launch {
            val comp = withContext(Dispatchers.IO) { db.companionDao().getById(companionId) }
            if (comp == null) {
                Toast.makeText(this@CompanionDuplicateActivity, "这个角色已经不在了", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            source = comp
            profile = RelationCodec.read(comp.personalityJson)

            binding.nameInput.setText(comp.name)
            binding.nameInput.setSelection(binding.nameInput.text?.length ?: 0)
            // 关系档案里的好感度可能是老数据推导值，这里统一按 profile 的真实值回填
            binding.affinitySlider.value = profile.affinity.toFloat()
            binding.affinityBig.text = profile.affinity.toString()
            renderKinds()
        }
    }

    /** 关系类型芯片：默认选中原角色的类型，点一下就换（不在这里落库，保存时统一写）。 */
    private fun renderKinds() {
        val group: ChipGroup = binding.kindGroup
        group.removeAllViews()
        RelationKind.entries.forEach { kind ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
            chip.id = View.generateViewId()
            // 自定义关系沿用原角色填的字（复制页是「继承」导向，不在此重新输入）
            chip.text = if (kind == RelationKind.CUSTOM) {
                profile.customLabel.ifBlank { kind.label }
            } else {
                kind.label
            }
            chip.isChecked = kind == profile.kind
            chip.setOnClickListener {
                for (i in 0 until group.childCount) {
                    (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                }
                // 切到预设类型时清掉自定义文字，避免留着脏字段
                profile = profile.copy(
                    kind = kind,
                    customLabel = if (kind == RelationKind.CUSTOM) profile.customLabel else "",
                )
            }
            group.addView(chip)
        }
    }

    /**
     * 保存数据到持久层。
     */
    private fun save() {
        if (saving) return
        val source = source ?: return
        var name = binding.nameInput.text?.toString()?.trim().orEmpty()
        if (name.isBlank()) {
            binding.nameInput.error = "给新角色起个名字"
            return
        }
        saving = true
        binding.btnSave.isEnabled = false

        lifecycleScope.launch {
            val affinity = binding.affinitySlider.value.toInt()
            // 名字可能在填写期间被别的会话占掉，保存时再查一次
            if (withContext(Dispatchers.IO) { db.companionDao().findByName(name).isNotEmpty() }) {
                name = source.name
            }
            val options = CompanionDuplicator.DuplicateOptions(
                name = name,
                kind = profile.kind,
                affinity = affinity,
                copyMemory = binding.copyMemorySwitch.isChecked,
            )
            val created = withContext(Dispatchers.IO) {
                val fresh = CompanionDuplicator.buildCopy(source, options)
                val id = db.companionDao().upsert(fresh)
                val saved = fresh.copy(id = id)
                if (options.copyMemory) {
                    CompanionDuplicator.copyMemoryTo(db, source.id, saved)
                }
                saved
            }
            val tier = AffinityTier.of(affinity).label
            Toast.makeText(
                this@CompanionDuplicateActivity,
                "已复制「${created.name}」：${profile.displayKindLabel} · $tier" +
                    if (binding.copyMemorySwitch.isChecked) "，记忆已带走" else "，从头认识",
                Toast.LENGTH_LONG,
            ).show()
            finish()
        }
    }

    companion object {
        private const val EXTRA_COMPANION_ID = "companionId"

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param companionId 角色标识
         * @return Intent 类型结果
         */
        fun intent(context: Context, companionId: Long): Intent =
            Intent(context, CompanionDuplicateActivity::class.java)
                .putExtra(EXTRA_COMPANION_ID, companionId)
    }
}
