package com.rabbitc.aicompanion.ui.memory

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.soul.SoulAnalyzer
import com.rabbitc.aicompanion.databinding.DialogMemoryEditBinding
import com.rabbitc.aicompanion.databinding.ActivityMemoryBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.soul.SoulActivity
import kotlinx.coroutines.launch

/**
 * 长期记忆页：按角色隔离，分「已启用 / 待确认 / 已停用」三档，
 * 记忆默认需要用户确认后才进入 AI 上下文。
 */
class MemoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMemoryBinding

    private val vm: MemoryViewModel by viewModels { MemoryViewModel.factory(this) }
    private val adapter = MemoryAdapter(
        onConfirm = { vm.confirm(it) },
        onDisable = { vm.setEnabled(it, false) },
        onEnable = { vm.setEnabled(it, true) },
        onEdit = { showEditDialog(it) },
        onDelete = { vm.delete(it) },
    )

    private var memories: List<MemoryEntity> = emptyList()
    private var insights: List<SoulInsightEntity> = emptyList()
    private var tab = MemoryViewModel.TAB_ENABLED
    private var selectedCompanion = 0L
    private var autoLearn = true

    /**
     * 从角色卡进来时锁定的角色；0 = 从设置页进来，可以自由切换。
     *
     * 锁定状态下整条角色筛选（顶部那排 chip）都不显示：既然只有一个角色，
     * 那一行既没有信息量也占地方。
     */
    private val scopeCompanionId: Long by lazy {
        intent.getLongExtra(EXTRA_COMPANION_ID, 0L)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityMemoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter

        listOf("已启用", "待确认", "已停用").forEach { binding.tabs.addTab(binding.tabs.newTab().setText(it)) }
        binding.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                tab = t.position
                render()
            }

            override fun onTabUnselected(t: TabLayout.Tab) = Unit
            override fun onTabReselected(t: TabLayout.Tab) = Unit
        })

        binding.autoLearnSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked != autoLearn) vm.setAutoLearn(checked)
        }
        binding.portraitBox.setOnClickListener {
            val id = if (scopeCompanionId > 0L) scopeCompanionId else selectedCompanion
            if (id > 0L) startActivity(SoulActivity.intent(this, id))
        }


        // 锁定角色要在 vm 的 init 之前设进去：init 只会在「还没选过」时才默认选第一个
        if (scopeCompanionId > 0L) {
            vm.selectCompanion(scopeCompanionId)
            binding.chipBar.isVisible = false
            binding.chipDivider.isVisible = false
        }

        observe()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.companions.collect { list ->
                        renderCompanionChips(list.map { it.id to it.name })
                    }
                }
                launch {
                    vm.memories.collect {
                        memories = it
                        render()
                    }
                }
                launch {
                    vm.autoLearn.collect {
                        autoLearn = it
                        binding.autoLearnSwitch.isChecked = it
                    }
                }
                launch {
                    vm.insights.collect {
                        insights = it
                        renderPortrait()
                    }
                }
                launch {
                    vm.selectedId.collect { selectedCompanion = it }
                }
            }
        }
    }

    private fun renderCompanionChips(items: List<Pair<Long, String>>) {
        // 只看一个人的时候不画筛选条：它没有第二个选项，画出来只会让人以为还能切
        if (scopeCompanionId > 0L) {
            binding.chipBar.isVisible = false
            binding.chipDivider.isVisible = false
            binding.headTitle.text = "长期记忆"
            return
        }
        val group: ChipGroup = binding.companionGroup
        group.removeAllViews()
        // 一个角色都没有时，筛选行和它下面的分割线都不该出现
        binding.chipDivider.isVisible = items.isNotEmpty()
        items.forEach { (id, name) ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = name
            chip.isChecked = id == selectedCompanion
            chip.setOnClickListener {
                for (i in 0 until group.childCount) {
                    (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                }
                vm.selectCompanion(id)
            }
            group.addView(chip)
        }
        group.isVisible = items.isNotEmpty()
    }

    /**
     * 记忆画像概览：只取启用的维度，按固定维度顺序排，最多 4 条拼成三行以内。
     * 完整描述、证据和历史版本点进画像页看。
     */
    private fun renderPortrait() {
        val enabled = insights.filter { it.enabled }
        binding.portraitMore.isVisible = enabled.isNotEmpty()
        if (enabled.isEmpty()) {
            binding.portraitText.text = "还没有形成画像。多聊几轮，AI 会慢慢记住你的偏好和相处方式。"
            return
        }
        val ordered = enabled.sortedBy {
            SoulAnalyzer.DIMENSIONS.indexOf(it.dimension).let { index ->
                if (index < 0) Int.MAX_VALUE else index
            }
        }
        // 不带维度标签，直接拼成一段话；句尾悬空的「并且 / 但是」由 MemoryPortraitText 削掉
        val summary = MemoryPortraitText.summary(ordered.map { it.description })
        if (summary.isBlank()) {
            binding.portraitMore.isVisible = false
            binding.portraitText.text = "还没有形成画像。多聊几轮，AI 会慢慢记住你的偏好和相处方式。"
            return
        }
        binding.portraitText.text = summary
    }

    private fun render() {
        val shown = MemoryViewModel.filter(memories, tab)
        adapter.submitList(shown)

        binding.emptyHint.isVisible = shown.isEmpty()
        binding.emptyHint.text = when (tab) {
            MemoryViewModel.TAB_PENDING -> "暂无待确认记忆。聊天后 AI 会提取候选记忆，或长按消息「标记记忆」。"
            MemoryViewModel.TAB_ENABLED -> "暂无启用的长期记忆。在「待确认」中确认后才会进入 AI 上下文。"
            else -> "暂无已停用记忆。"
        }

        val counts = intArrayOf(
            MemoryViewModel.filter(memories, MemoryViewModel.TAB_ENABLED).size,
            MemoryViewModel.filter(memories, MemoryViewModel.TAB_PENDING).size,
            MemoryViewModel.filter(memories, MemoryViewModel.TAB_DISABLED).size,
        )
        val titles = listOf("已启用", "待确认", "已停用")
        counts.forEachIndexed { index, count ->
            binding.tabs.getTabAt(index)?.text = "${titles[index]}($count)"
        }
    }

    private fun showEditDialog(item: MemoryEntity) {
        val d = DialogMemoryEditBinding.inflate(layoutInflater)
        d.contentInput.setText(item.content)

        var category = item.category
        val group: ChipGroup = d.categoryGroup
        MemoryViewModel.CATEGORIES.forEach { option ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = option
            chip.isChecked = option == category
            chip.setOnClickListener {
                for (i in 0 until group.childCount) {
                    (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                }
                category = option
            }
            group.addView(chip)
        }

        val dialog = MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("编辑记忆")
            .setView(d.root)
            .setPositiveButton("保存") { _, _ ->
                vm.edit(item, d.contentInput.text.toString().trim(), category)
            }
            .setNegativeButton("取消", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(Dialog.BUTTON_POSITIVE)?.isEnabled = d.contentInput.text.isNotBlank()
        }
        dialog.show()
    }

    override fun onDestroy() {
        super.onDestroy()
        binding.list.adapter = null
    }


    companion object {
        private const val EXTRA_COMPANION_ID = "companionId"

        /** 打开这一页；`companionId > 0` 时只看这个角色的内容，0 = 不限（顶部保留角色筛选）。 */
        fun intent(context: Context, companionId: Long = 0L): Intent =
            Intent(context, MemoryActivity::class.java).putExtra(EXTRA_COMPANION_ID, companionId)
    }
}
