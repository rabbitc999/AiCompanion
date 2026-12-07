package com.rabbitc.aicompanion.ui.soul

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
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.common.Paging
import com.rabbitc.aicompanion.core.memory.MemoryConfidence
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.databinding.DialogTextEditBinding
import com.rabbitc.aicompanion.core.voice.SpeechText
import com.rabbitc.aicompanion.databinding.ActivitySoulBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 记忆画像页。洞察一律标注可信度与依据条数，可查看证据消息、历史版本，
 * 并可修改描述 / 标记不准确 / 停用 / 删除；分析开关关闭后不再产生新画像。
 */
class SoulActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySoulBinding

    private val vm: SoulViewModel by viewModels { SoulViewModel.factory(this) }
    private val adapter = SoulAdapter(
        onEvidence = { vm.showEvidence(it) },
        onHistory = { vm.showHistory(it) },
        onEdit = { showEditDialog(it) },
        onToggle = { vm.setEnabled(it, !it.enabled) },
        onInaccurate = { vm.markInaccurate(it) },
        onDelete = { confirmDelete(it) },
    )

    private var insights: List<SoulInsightEntity> = emptyList()
    private var selectedCompanion = 0L
    private var soulEnabled = false
    private var autoUpdate = false
    private var historyShown = false
    private var evidenceShown = false

    /** 可信度筛选 + 分页：和长期记忆页同一套口径（高可信 ≥90%）。 */
    private var confidence = CONFIDENCE_ALL
    private var page = 0
    private var matched: List<SoulInsightEntity> = emptyList()

    /** 从角色卡进来时锁定的角色；0 = 从设置页进来，可以自由切换（同 [MemoryFragment]）。 */
    private val scopeCompanionId: Long by lazy {
        intent.getLongExtra(EXTRA_COMPANION_ID, 0L)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivitySoulBinding.inflate(layoutInflater)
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

        binding.btnAnalyze.setOnClickListener { vm.analyze() }
        binding.soulSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked != soulEnabled) vm.setSoulEnabled(checked)
        }
        binding.autoUpdateSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked != autoUpdate) vm.setAutoUpdate(checked)
        }
        setupConfidenceChips()
        binding.pagerBar.btnPrevPage.setOnClickListener {
            if (page > 0) {
                page--
                renderInsights()
                binding.list.scrollToPosition(0)
            }
        }
        binding.pagerBar.btnNextPage.setOnClickListener {
            if (page < Paging.pageCount(matched.size, PAGE_SIZE) - 1) {
                page++
                renderInsights()
                binding.list.scrollToPosition(0)
            }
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
                launch { vm.companions.collect { renderCompanionChips(it.map { c -> c.id to c.name }) } }
                launch {
                    vm.selectedId.collect {
                        selectedCompanion = it
                        page = 0
                        renderInsights()
                    }
                }
                launch {
                    vm.insights.collect {
                        insights = it
                        renderInsights()
                    }
                }
                launch {
                    vm.soulEnabled.collect {
                        soulEnabled = it
                        binding.soulSwitch.isChecked = it
                    }
                }
                launch {
                    vm.autoUpdate.collect {
                        autoUpdate = it
                        binding.autoUpdateSwitch.isChecked = it
                    }
                }
                launch {
                    vm.analyzing.collect {
                        binding.btnAnalyze.isEnabled = !it
                        binding.btnAnalyze.text = if (it) "分析中…" else "立即分析"
                    }
                }
                launch {
                    vm.lastResult.collect {
                        binding.resultText.isVisible = it.isNotEmpty()
                        binding.resultText.text = it
                    }
                }
                launch { vm.history.collect { showHistoryDialog(it) } }
                launch { vm.evidence.collect { showEvidenceDialog(it) } }
            }
        }
    }

    /** 可信度筛选：与长期记忆页同一个 90% 分界。 */
    private fun setupConfidenceChips() {
        val threshold = "${(MemoryConfidence.THRESHOLD * 100).toInt()}%"
        val labels = listOf("全部", "高可信 ≥$threshold", "低可信 <$threshold")
        val group: ChipGroup = binding.confidenceGroup
        group.removeAllViews()
        labels.forEachIndexed { index, label ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = label
            chip.isChecked = index == CONFIDENCE_ALL
            chip.setOnClickListener {
                confidence = index
                page = 0
                for (i in 0 until group.childCount) {
                    (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                }
                renderInsights()
            }
            group.addView(chip)
        }
    }

    /** 筛选 + 分页一起算；画像是按维度存的，一页 10 条足够，超了才出现分页条。 */
    private fun renderInsights() {
        matched = insights.filter {
            when (confidence) {
                CONFIDENCE_HIGH -> it.confidence >= MemoryConfidence.THRESHOLD
                CONFIDENCE_LOW -> it.confidence < MemoryConfidence.THRESHOLD
                else -> true
            }
        }
        page = Paging.clampPage(page, matched.size, PAGE_SIZE)
        adapter.submitList(Paging.slice(matched, page, PAGE_SIZE))

        val pages = Paging.pageCount(matched.size, PAGE_SIZE)
        binding.pagerBar.root.isVisible = pages > 1
        if (pages > 1) {
            binding.pagerBar.pageInfo.text = Paging.label(page, matched.size, PAGE_SIZE)
            binding.pagerBar.btnPrevPage.isEnabled = page > 0
            binding.pagerBar.btnNextPage.isEnabled = page < pages - 1
            binding.pagerBar.btnPrevPage.alpha = if (page > 0) 1f else 0.4f
            binding.pagerBar.btnNextPage.alpha = if (page < pages - 1) 1f else 0.4f
        }

        binding.emptyHint.isVisible = matched.isEmpty()
        binding.emptyHint.text = if (confidence != CONFIDENCE_ALL && matched.isEmpty()) {
            "没有符合可信度筛选的画像。"
        } else {
            "还没有画像洞察。多聊一些，再点「立即分析」。"
        }
    }

    private fun renderCompanionChips(items: List<Pair<Long, String>>) {        // 只看一个人的时候不画筛选条：没有第二个选项，画出来只会让人以为还能切
        if (scopeCompanionId > 0L) {
            binding.chipBar.isVisible = false
            binding.chipDivider.isVisible = false
            binding.headTitle.text = "记忆画像"
            return
        }
        val group: ChipGroup = binding.companionGroup
        group.removeAllViews()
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
        // 一个角色都没有时，那条分割线也不该留在页面上
        binding.chipDivider.isVisible = items.isNotEmpty()
    }

    private fun showHistoryDialog(state: SoulViewModel.HistoryState) {
        val insight = state.insight
        if (insight == null) {
            historyShown = false
            return
        }
        if (historyShown) return
        historyShown = true
        val text = if (state.history.isEmpty()) {
            "暂无历史版本"
        } else {
            state.history.joinToString("\n\n") {
                "v${it.version} · ${(it.confidence * 100).toInt()}%\n${it.description}"
            }
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("「${insight.dimension}」历史版本")
            .setMessage(text)
            .setPositiveButton("关闭") { _, _ -> vm.closeHistory() }
            .setOnDismissListener { vm.closeHistory() }
            .show()
    }

    private fun showEvidenceDialog(state: SoulViewModel.EvidenceState) {
        if (state.messages.isEmpty()) {
            evidenceShown = false
            return
        }
        if (evidenceShown) return
        evidenceShown = true
        val text = state.messages.joinToString("\n\n") { m ->
            // 证据消息可能带画图源码，弹窗里只给预览（图片用 [图片] 占位）
            "${if (m.role == "user") "用户" else "角色"}：${SpeechText.preview(m.content, 120)}"
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("证据消息")
            .setMessage(text)
            .setPositiveButton("关闭") { _, _ -> vm.closeEvidence() }
            .setOnDismissListener { vm.closeEvidence() }
            .show()
    }

    private fun showEditDialog(item: SoulInsightEntity) {
        val d = DialogTextEditBinding.inflate(layoutInflater)
        d.textInput.setText(item.description)
        val dialog = MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("修改「${item.dimension}」描述")
            .setView(d.root)
            .setPositiveButton("保存") { _, _ ->
                vm.editDescription(item, d.textInput.text.toString().trim())
            }
            .setNegativeButton("取消", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(Dialog.BUTTON_POSITIVE)?.isEnabled = d.textInput.text.isNotBlank()
        }
        dialog.show()
    }

    private fun confirmDelete(item: SoulInsightEntity) {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除「${item.dimension}」洞察？")
            .setMessage("历史版本会一并删除，重新分析后会生成新的洞察。")
            .setPositiveButton("删除") { _, _ -> vm.delete(item) }
            .setNegativeButton("取消", null)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        binding.list.adapter = null
    }


    companion object {
        private const val EXTRA_COMPANION_ID = "companionId"
        private const val PAGE_SIZE = 10

        private const val CONFIDENCE_ALL = 0
        private const val CONFIDENCE_HIGH = 1
        private const val CONFIDENCE_LOW = 2

        /** 打开这一页；`companionId > 0` 时只看这个角色的内容，0 = 不限（顶部保留角色筛选）。 */
        fun intent(context: Context, companionId: Long = 0L): Intent =
            Intent(context, SoulActivity::class.java).putExtra(EXTRA_COMPANION_ID, companionId)
    }
}
