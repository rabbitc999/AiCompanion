package com.rabbitc.aicompanion.ui.memory

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.common.Paging
import com.rabbitc.aicompanion.core.memory.MemoryConfidence
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.soul.SoulAnalyzer
import com.rabbitc.aicompanion.databinding.DialogMemoryEditBinding
import com.rabbitc.aicompanion.databinding.ActivityMemoryBinding
import com.rabbitc.aicompanion.ui.MetroInsets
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

    /** 内容搜索 / 可信度筛选 / 批量管理 / 分页，都是页面内状态，不落库。 */
    private var query = ""
    private var confidence = MemoryViewModel.CONFIDENCE_ALL
    private var selectionMode = false
    private var page = 0
    private var matched: List<MemoryEntity> = emptyList()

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
        adapter.onSelectionChanged = { updateSelectionBar() }

        setupConfidenceChips()
        binding.memorySearch.doAfterTextChanged { editable ->
            query = editable?.toString().orEmpty()
            page = 0
            exitSelection()
            render()
        }
        binding.btnManage.setOnClickListener {
            if (selectionMode) exitSelection() else enterSelection()
        }
        binding.btnSelectAll.setOnClickListener {
            adapter.selectAll(matched.map { it.id })
            updateSelectionBar()
        }
        binding.btnBatchEnable.setOnClickListener { batchSetEnabled(true) }
        binding.btnBatchDisable.setOnClickListener { batchSetEnabled(false) }
        binding.btnBatchDelete.setOnClickListener { confirmBatchDelete() }
        binding.pagerBar.btnPrevPage.setOnClickListener {
            if (page > 0) {
                page--
                render()
                binding.list.scrollToPosition(0)
            }
        }
        binding.pagerBar.btnNextPage.setOnClickListener {
            if (page < Paging.pageCount(matched.size, PAGE_SIZE) - 1) {
                page++
                render()
                binding.list.scrollToPosition(0)
            }
        }

        listOf("已启用", "待确认", "已停用").forEach { binding.tabs.addTab(binding.tabs.newTab().setText(it)) }
        binding.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                tab = t.position
                page = 0
                exitSelection()
                render()
            }

            override fun onTabUnselected(t: TabLayout.Tab) = Unit
            override fun onTabReselected(t: TabLayout.Tab) = Unit
        })

        binding.autoLearnSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked != autoLearn) vm.setAutoLearn(checked)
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
            binding.portraitText.text = "还没有形成画像。多聊几轮，AI 会慢慢记住你的偏好和相处方式。"
            return
        }
        binding.portraitText.text = summary
    }

    private fun render() {
        matched = MemoryViewModel.filter(memories, tab, query, confidence)
        page = Paging.clampPage(page, matched.size, PAGE_SIZE)
        val shown = Paging.slice(matched, page, PAGE_SIZE)
        // 先裁掉不可见的勾选，再提交新列表；避免在 DiffUtil 回调里 notify 引起 RecyclerView 抖动
        adapter.retainOnly(matched.map { it.id })
        adapter.submitList(shown) {
            updateSelectionBar()
        }
        renderPager()

        binding.emptyHint.isVisible = matched.isEmpty()
        binding.emptyHint.text = when {
            query.isNotBlank() || confidence != MemoryViewModel.CONFIDENCE_ALL -> "没有匹配的记忆。"
            tab == MemoryViewModel.TAB_PENDING -> "暂无待确认记忆。聊天后 AI 会提取候选记忆，或长按消息「标记记忆」。"
            tab == MemoryViewModel.TAB_ENABLED -> "暂无启用的长期记忆。在「待确认」中确认后才会进入 AI 上下文。"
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

    /** 只显示超过一页的分页条；页码信息统一走 [Paging]，不要页面自己拼。 */
    private fun renderPager() {
        val pages = Paging.pageCount(matched.size, PAGE_SIZE)
        binding.pagerBar.root.isVisible = pages > 1
        if (pages <= 1) return
        binding.pagerBar.pageInfo.text = Paging.label(page, matched.size, PAGE_SIZE)
        binding.pagerBar.btnPrevPage.isEnabled = page > 0
        binding.pagerBar.btnNextPage.isEnabled = page < pages - 1
        binding.pagerBar.btnPrevPage.alpha = if (page > 0) 1f else 0.4f
        binding.pagerBar.btnNextPage.alpha = if (page < pages - 1) 1f else 0.4f
    }

    /** 三档可信度筛选：和分页筛选叠加，搜索框则叠加在两者之上。 */
    private fun setupConfidenceChips() {
        val threshold = "${(MemoryConfidence.THRESHOLD * 100).toInt()}%"
        val labels = listOf("全部", "高可信 ≥$threshold", "低可信 <$threshold")
        val group: ChipGroup = binding.confidenceGroup
        group.removeAllViews()
        labels.forEachIndexed { index, label ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = label
            chip.isChecked = index == MemoryViewModel.CONFIDENCE_ALL
            chip.setOnClickListener {
                confidence = index
                page = 0
                for (i in 0 until group.childCount) {
                    (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                }
                exitSelection()
                render()
            }
            group.addView(chip)
        }
    }

    private fun enterSelection() {
        selectionMode = true
        adapter.setSelectionMode(true)
        binding.btnManage.text = "完成"
        binding.selectionBar.isVisible = true
        updateSelectionBar()
    }

    private fun exitSelection() {
        if (!selectionMode) return
        selectionMode = false
        adapter.setSelectionMode(false)
        binding.btnManage.text = "管理"
        binding.selectionBar.isVisible = false
    }

    private fun updateSelectionBar() {
        if (!selectionMode) return
        val count = adapter.selectedIds().size
        binding.selectionInfo.text = "已选 $count 项"
        listOf(binding.btnBatchEnable, binding.btnBatchDisable, binding.btnBatchDelete).forEach {
            it.isEnabled = count > 0
            it.alpha = if (count > 0) 1f else 0.4f
        }
    }

    private fun batchSetEnabled(enabled: Boolean) {
        val ids = adapter.selectedIds()
        if (ids.isEmpty()) {
            Toast.makeText(this, "先勾选记忆", Toast.LENGTH_SHORT).show()
            return
        }
        vm.setEnabled(ids, enabled)
        Toast.makeText(
            this,
            if (enabled) "已启用 ${ids.size} 条记忆" else "已停用 ${ids.size} 条记忆",
            Toast.LENGTH_SHORT,
        ).show()
        exitSelection()
    }

    private fun confirmBatchDelete() {
        val ids = adapter.selectedIds()
        if (ids.isEmpty()) {
            Toast.makeText(this, "先勾选记忆", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除所选记忆")
            .setMessage("将删除 ${ids.size} 条记忆，无法恢复。")
            .setPositiveButton("删除") { _, _ ->
                vm.delete(ids)
                exitSelection()
            }
            .setNegativeButton("取消", null)
            .show()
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
        private const val PAGE_SIZE = 20

        /** 打开这一页；`companionId > 0` 时只看这个角色的内容，0 = 不限（顶部保留角色筛选）。 */
        fun intent(context: Context, companionId: Long = 0L): Intent =
            Intent(context, MemoryActivity::class.java).putExtra(EXTRA_COMPANION_ID, companionId)
    }
}
