package com.rabbitc.aicompanion.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.companion.CustomConflict
import com.rabbitc.aicompanion.core.companion.CustomTrait
import com.rabbitc.aicompanion.core.companion.CustomTraitCatalog
import com.rabbitc.aicompanion.core.companion.CustomTraitCategory
import com.rabbitc.aicompanion.core.companion.CustomTraits
import com.rabbitc.aicompanion.core.companion.CustomTraitsStore
import com.rabbitc.aicompanion.core.companion.ForeignConflict
import com.rabbitc.aicompanion.core.companion.SystemTraits
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityCustomTraitEditBinding
import com.rabbitc.aicompanion.ui.AutoSaveText
import com.rabbitc.aicompanion.ui.MetroInsets
import java.util.UUID

/**
 * 单个性格标签的新增 / 编辑 / 只读详情页。
 *
 * 三种模式：
 * - 新增：带分类选择，填好名字即自动落库；
 * - 编辑自定义项：分类锁死，改动即自动保存，可删除；
 * - 只读（点开内置标签）：和编辑页共用同一套输入框，仅把输入框设为不可编辑，删除、矛盾编辑全部隐藏。
 *
 * 矛盾声明不在本页编辑——它是一条一条的关系，独立页才放得下「选一个对方标签 + 原因」。
 * 本条自己声明的行带箭头、点进去改这一条；写在别的标签上的行——自定义来源也带箭头，
 * 点进去跳到原作者标签按原方向改、目标锁定；内置来源只读，点进去看内置详情。
 * 新增标签在名字合法时立刻落库并把新 id 回填本页，后续解释 / 示例 / 矛盾都直接更新同一条。
 */
class CustomTraitEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCustomTraitEditBinding

    /** null 表示新增；非空表示在改这条自定义项。 */
    private var editingId: String? = null
    /** 非空表示在看内置标签的只读详情。 */
    private var builtinLabel: String? = null
    private val readOnly get() = builtinLabel != null

    private var category: CustomTraitCategory = CustomTraitCategory.STYLE
    private var catalog: CustomTraitCatalog = CustomTraitCatalog()
    /** 当前展示的标签配置；编辑页改名后仍按原名字查「别人指向我」的声明。 */
    private var shownTrait: CustomTrait? = null
    /** 本条自己声明的矛盾，保存时写回仓库。 */
    private var conflicts: List<CustomConflict> = emptyList()
    /** 写在别的标签上、指向本标签的矛盾，不参与本页保存；可跳到原作者标签按原方向编辑。 */
    private var externalConflicts: List<ForeignConflict> = emptyList()
    /** 从别的标签跳来编辑某一条时，记下索引，编辑完直接落库。 */
    private var focusConflictIndex: Int = -1
    /** 跳来编辑时要锁定的目标（来源标签名），保证方向不被改错。 */
    private var focusLockTarget: String? = null

    // ---- 自动保存状态 ----
    /** 回填期间关掉自动保存；[saving] 防止并发写目录。 */
    private var loading = true
    /** 目录落库进行中；屏蔽新的自动保存，避免并发覆盖整份 JSON 目录。 */
    private var saving = false
    /** 落库期间又有改动时置位；这轮写完后再补跑一次，保证最终内容进目录。 */
    private var saveAgain = false
    private val autoSave = AutoSaveText(lifecycleScope, enabled = { !loading && !saving }) {
        save()
    }

    private val conflictEditor = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            conflicts = TraitConflictsActivity.readResult(result.data)
            renderConflictPreview()
            autoSave.trigger()
        }
    }

    /** 进对方标签页看声明；对方改完回来要重算「别人指向我」的列表。 */
    private val otherTraitLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            catalog = CustomTraitsStore.load(this)
            refreshConflictData()
            renderConflictPreview()
        }
    }

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityCustomTraitEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        catalog = CustomTraitsStore.load(this)
        editingId = intent.getStringExtra(EXTRA_TRAIT_ID)
        builtinLabel = intent.getStringExtra(EXTRA_BUILTIN_LABEL)
        focusConflictIndex = intent.getIntExtra(EXTRA_FOCUS_CONFLICT_INDEX, -1)
        focusLockTarget = intent.getStringExtra(EXTRA_FOCUS_LOCK_TARGET)
        // 只读模式预填内置配置；找不到就用空详情（仍能看清这是个只读页）。
        val shown: CustomTrait? = builtinLabel?.let { SystemTraits.builtinConfigOf(it) }
            ?: editingId?.let { id -> catalog.traits.firstOrNull { it.id == id } }
        shownTrait = shown

        if (shown != null) category = shown.category
        else intent.getStringExtra(EXTRA_CATEGORY)?.let { key ->
            CustomTraitCategory.entries.firstOrNull { it.key == key }?.let { category = it }
        }
        refreshConflictData()

        binding.title.text = when {
            readOnly -> "内置标签详情"
            editingId == null -> "添加自定义标签"
            else -> "编辑自定义标签"
        }
        binding.btnBack.setOnClickListener { finish() }
        binding.btnDelete.visibility = if (readOnly || editingId == null) View.GONE else View.VISIBLE
        binding.btnDelete.setOnClickListener { confirmDelete() }
        binding.btnEditConflicts.setOnClickListener { openConflictEditor(-1) }

        if (shown != null) {
            binding.labelInput.setText(shown.label)
            binding.labelInput.setSelection(shown.label.length)
            binding.explanationInput.setText(shown.explanation)
            binding.examplesInput.setText(shown.examples)
        }
        if (readOnly) applyReadOnly()

        buildCategories()
        renderConflictPreview()
        // ---- 控件绑定 ----
        // 先解除 loading 屏蔽再挂监听：回填已结束，此后用户输入才允许触发自动保存；
        // 只读页不挂监听，内置标签的配置永远不会被改写。
        loading = false
        if (!readOnly) {
            autoSave.watch(binding.labelInput, binding.explanationInput, binding.examplesInput)
        }
        // 从被指向的标签跳来改某一条：直接打开那条编辑器，方向锁定为来源标签。
        if (focusConflictIndex in conflicts.indices && focusLockTarget != null) {
            openConflictEditor(focusConflictIndex, focusLockTarget)
        }
    }

    /**
     * 退出前补写最后一笔未落盘的改动：防抖计时可能还没到期，
     * 由 [AutoSaveText.flush] 用独立作用域保证目录写入不被生命周期取消打断。
     */
    override fun onPause() {
        autoSave.flush()
        super.onPause()
    }

    /** 自己的声明归本页保存；别人指向来的单独列出来，供跳到原作者标签按原方向编辑。 */
    private fun refreshConflictData() {
        val ownLabel = shownTrait?.label.orEmpty()
        conflicts = shownTrait?.conflicts.orEmpty()
        externalConflicts = if (ownLabel.isNotBlank()) {
            CustomTraits.foreignConflictsAbout(ownLabel, catalog)
        } else {
            emptyList()
        }
    }

    /** 只读页：和编辑页共用同一套输入框，只把三个输入框设为不可编辑；删除 / 矛盾编辑入口全部收起。 */
    private fun applyReadOnly() {
        listOf(binding.labelInput, binding.explanationInput, binding.examplesInput).forEach { input ->
            input.isEnabled = false
            input.isFocusable = false
            input.isCursorVisible = false
        }
        binding.btnEditConflicts.visibility = View.GONE
        binding.categoryLabel.visibility = View.GONE
        binding.categoryGroup.visibility = View.GONE
    }

    /** 分类新建时可选，编辑 / 只读时锁死：改分类等于偷偷挪走了角色已选的标签。 */
    private fun buildCategories() {
        val show = !readOnly && editingId == null
        binding.categoryLabel.visibility = if (show) View.VISIBLE else View.GONE
        binding.categoryGroup.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return

        CustomTraitCategory.entries.forEach { option ->
            val chip = (layoutInflater.inflate(R.layout.chip_qq, binding.categoryGroup, false) as Chip).apply {
                id = View.generateViewId()
                text = option.label
                isChecked = option == category
                setOnClickListener {
                    for (i in 0 until binding.categoryGroup.childCount) {
                        (binding.categoryGroup.getChildAt(i) as? Chip)?.isChecked =
                            binding.categoryGroup.getChildAt(i) === this
                    }
                    category = option
                    autoSave.trigger()
                }
            }
            binding.categoryGroup.addView(chip)
        }
    }

    /**
     * 矛盾列表：自己声明的行带箭头、点进去改本条；别人指向来的行——
     * 自定义标签写的带箭头，点进去跳到原作者标签按原方向改、目标锁定；
     * 内置标签写的是代码只读配置，不带箭头，点进去看内置详情。完全无关时收起整张卡。
     */
    private fun renderConflictPreview() {
        binding.cardConflicts.visibility =
            if (conflicts.isEmpty() && externalConflicts.isEmpty()) View.GONE else View.VISIBLE
        binding.conflictPreview.removeAllViews()
        conflicts.forEachIndexed { index, conflict ->
            appendConflictRow(conflict, showChevron = !readOnly) {
                openConflictEditor(index)
            }
        }
        externalConflicts.forEach { foreign ->
            val display = CustomConflict(foreign.ownerLabel, foreign.conflict.reason)
            appendConflictRow(display, showChevron = foreign.ownerId != null) {
                openAuthorTrait(foreign)
            }
        }
    }

    /** 渲染一行矛盾：[showChevron] 决定是否画可编辑箭头，点击动作由调用方给。 */
    private fun appendConflictRow(
        conflict: CustomConflict,
        showChevron: Boolean,
        onClick: () -> Unit,
    ) {
        val row = layoutInflater.inflate(
            R.layout.item_conflict_preview, binding.conflictPreview, false,
        )
        row.findViewById<TextView>(R.id.conflictTargetText).text = "和「${conflict.other}」矛盾"
        row.findViewById<TextView>(R.id.conflictReasonText).apply {
            text = conflict.reason.ifBlank { "原因未填写" }
            visibility = if (conflict.reason.isBlank()) View.GONE else View.VISIBLE
        }
        row.findViewById<View>(R.id.conflictChevron).visibility =
            if (showChevron) View.VISIBLE else View.GONE
        row.isClickable = true
        row.isFocusable = true
        row.setOnClickListener { onClick() }
        binding.conflictPreview.addView(row)
    }

    /**
     * 跳到声明这条矛盾的标签：[ForeignConflict.ownerId] 为空说明是内置只读配置，开只读详情；
     * 自定义项则带着索引和锁定目标进编辑页，打开后直接定位到那一条按原方向改。
     */
    private fun openAuthorTrait(foreign: ForeignConflict) {
        val intent = if (foreign.ownerId == null) {
            CustomTraitEditActivity.builtinIntent(this, foreign.ownerLabel)
        } else {
            CustomTraitEditActivity.intent(
                this,
                traitId = foreign.ownerId,
                focusConflictIndex = foreign.index,
                focusLockTarget = shownTrait?.label ?: builtinLabel.orEmpty(),
            )
        }
        otherTraitLauncher.launch(intent)
    }

    /**
     * 打开单条矛盾编辑页：[editIndex] 为 -1 时新增，否则替换该条。
     * [lockedTarget] 非空时目标锁定，只改原因——从被指向的标签反向跳来时用。
     */
    private fun openConflictEditor(editIndex: Int, lockedTarget: String? = null) {
        if (readOnly) return
        val ownLabel = shownTrait?.label.orEmpty()
        val intent = TraitConflictsActivity.intent(
            this, conflicts, ownLabel, editIndex, lockedTarget,
        )
        conflictEditor.launch(intent)
    }

    // ---- 自动保存落库 ----
    /**
     * 自动保存数据到持久层：名字不合法时只标红输入框、不打断输入；不 finish。
     */
    private suspend fun save() {
        if (readOnly) return
        // 整份目录是一次性读改写的 JSON，落库期间挡住并发写；新改动记到 saveAgain 里补跑。
        if (saving) {
            saveAgain = true
            return
        }
        saving = true
        try {
            val label = binding.labelInput.text.toString().trim()
            val error = CustomTraits.validateLabel(label, catalog, editingId)
            // 用输入框 error 而非 Toast：用户还在打字，弹窗会挡住键盘且打断输入节奏。
            binding.labelInput.error = error
            if (error != null) return
            val trait = CustomTrait(
                id = editingId ?: UUID.randomUUID().toString(),
                category = category,
                label = label,
                explanation = binding.explanationInput.text.toString().trim()
                    .take(CustomTraits.DETAIL_MAX),
                examples = binding.examplesInput.text.toString().trim()
                    .take(CustomTraits.DETAIL_MAX),
                conflicts = conflicts,
            )
            val next = if (editingId == null) {
                CustomTraitCatalog(catalog.traits + trait)
            } else {
                CustomTraitCatalog(catalog.traits.map { if (it.id == trait.id) trait else it })
            }
            CustomTraitsStore.save(this, next)
            // 新增标签首次落库后回填 id：后续解释 / 示例 / 矛盾改动更新同一条，不再追加新标签。
            editingId = trait.id
            shownTrait = trait
            this.catalog = next
            refreshConflictData()
            setResult(Activity.RESULT_OK)
        } finally {
            // 名字校验失败或写库异常也要解锁，否则之后所有自动保存都被挡住。
            saving = false
        }
        if (saveAgain) {
            saveAgain = false
            save()
        }
    }

    /** 删除前二次确认：标签一旦删除，勾选过它的角色会静默失去该项。 */
    private fun confirmDelete() {
        val label = binding.labelInput.text?.toString().orEmpty().ifBlank { "这个标签" }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除标签「$label」？")
            .setMessage("已选这个标签的角色会一并失去它，无法恢复。")
            .setPositiveButton("删除") { _, _ -> delete() }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 删除数据。
     */
    private fun delete() {
        val id = editingId ?: return
        CustomTraitsStore.delete(this, id)
        setResult(Activity.RESULT_OK)
        finish()
    }

    companion object {
        private const val EXTRA_TRAIT_ID = "trait_id"
        private const val EXTRA_CATEGORY = "category"
        private const val EXTRA_BUILTIN_LABEL = "builtin_label"
        private const val EXTRA_FOCUS_CONFLICT_INDEX = "focus_conflict_index"
        private const val EXTRA_FOCUS_LOCK_TARGET = "focus_lock_target"

        /**
         * 新增 / 编辑自定义项。
         * [focusConflictIndex] / [focusLockTarget] 用于从被指向的标签跳来直接改某条矛盾。
         */
        fun intent(
            context: Context,
            traitId: String? = null,
            category: CustomTraitCategory? = null,
            focusConflictIndex: Int = -1,
            focusLockTarget: String? = null,
        ): Intent = Intent(context, CustomTraitEditActivity::class.java).apply {
            if (traitId != null) putExtra(EXTRA_TRAIT_ID, traitId)
            if (category != null) putExtra(EXTRA_CATEGORY, category.key)
            if (focusConflictIndex >= 0) putExtra(EXTRA_FOCUS_CONFLICT_INDEX, focusConflictIndex)
            if (focusLockTarget != null) putExtra(EXTRA_FOCUS_LOCK_TARGET, focusLockTarget)
        }

        /** 只读查看内置标签的系统配置。 */
        fun builtinIntent(context: Context, label: String): Intent =
            Intent(context, CustomTraitEditActivity::class.java)
                .putExtra(EXTRA_BUILTIN_LABEL, label)
    }
}
