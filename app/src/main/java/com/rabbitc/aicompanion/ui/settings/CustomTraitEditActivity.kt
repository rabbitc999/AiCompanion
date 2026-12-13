package com.rabbitc.aicompanion.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.Chip
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.companion.CustomConflict
import com.rabbitc.aicompanion.core.companion.CustomTrait
import com.rabbitc.aicompanion.core.companion.CustomTraitCatalog
import com.rabbitc.aicompanion.core.companion.CustomTraitCategory
import com.rabbitc.aicompanion.core.companion.CustomTraits
import com.rabbitc.aicompanion.core.companion.CustomTraitsStore
import com.rabbitc.aicompanion.core.companion.SystemTraits
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityCustomTraitEditBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import java.util.UUID

/**
 * 单个性格标签的新增 / 编辑 / 只读详情页。
 *
 * 三种模式：
 * - 新增：带分类选择，可保存；
 * - 编辑自定义项：分类锁死，可保存 / 删除；
 * - 只读（点开内置标签）：和编辑页共用同一套输入框，仅把输入框设为不可编辑，保存、删除、矛盾编辑全部隐藏。
 *
 * 矛盾声明不在本页编辑——它是一条一条的关系，独立页才放得下「选一个对方标签 + 原因」。
 * 本页把矛盾渲染成可点击列表，点某条只编辑那一条；返回后整份列表换掉再重铺。
 * 新增标签还没落库，所以列表以状态字段保存在本页，保存标签时才一起写进仓库。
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
    private var conflicts: List<CustomConflict> = emptyList()

    private val conflictEditor = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            conflicts = TraitConflictsActivity.readResult(result.data)
            renderConflictPreview()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityCustomTraitEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        catalog = CustomTraitsStore.load(this)
        editingId = intent.getStringExtra(EXTRA_TRAIT_ID)
        builtinLabel = intent.getStringExtra(EXTRA_BUILTIN_LABEL)
        // 只读模式预填内置配置；找不到就用空详情（仍能看清这是个只读页）。
        val shown: CustomTrait? = builtinLabel?.let { SystemTraits.builtinConfigOf(it) }
            ?: editingId?.let { id -> catalog.traits.firstOrNull { it.id == id } }

        if (shown != null) category = shown.category
        else intent.getStringExtra(EXTRA_CATEGORY)?.let { key ->
            CustomTraitCategory.entries.firstOrNull { it.key == key }?.let { category = it }
        }
        conflicts = shown?.conflicts.orEmpty()

        binding.title.text = when {
            readOnly -> "内置标签详情"
            editingId == null -> "添加自定义标签"
            else -> "编辑自定义标签"
        }
        binding.btnSave.visibility = if (readOnly) View.GONE else View.VISIBLE
        binding.btnSave.setOnClickListener { save() }
        binding.btnBack.setOnClickListener { finish() }
        binding.btnDelete.visibility = if (readOnly || editingId == null) View.GONE else View.VISIBLE
        binding.btnDelete.setOnClickListener { delete() }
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
    }

    /** 只读页：和编辑页共用同一套输入框，只把三个输入框设为不可编辑；删除 / 保存 / 矛盾编辑入口全部收起。 */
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
                }
            }
            binding.categoryGroup.addView(chip)
        }
    }

    /**
     * 矛盾列表：每行显示「和谁矛盾 + 原因」，点进去只编辑这一条。
     * 只读页保留列表给人看，但不挂点击事件。
     */
    private fun renderConflictPreview() {
        binding.conflictPreview.removeAllViews()
        conflicts.forEachIndexed { index, conflict ->
            val row = layoutInflater.inflate(
                R.layout.item_conflict_preview, binding.conflictPreview, false,
            )
            row.findViewById<TextView>(R.id.conflictTargetText).text = "和「${conflict.other}」矛盾"
            row.findViewById<TextView>(R.id.conflictReasonText).apply {
                text = conflict.reason.ifBlank { "原因未填写" }
                visibility = if (conflict.reason.isBlank()) View.GONE else View.VISIBLE
            }
            if (!readOnly) row.setOnClickListener { openConflictEditor(index) }
            binding.conflictPreview.addView(row)
        }
    }

    /**
     * 打开单条矛盾编辑页：[editIndex] 为 -1 时新增，否则替换该条。
     * 标签名还没落库也能配矛盾——以当前输入框里的名字作为「自己」传过去排除。
     */
    private fun openConflictEditor(editIndex: Int) {
        if (readOnly) return
        val ownLabel = binding.labelInput.text.toString().trim()
        val intent = TraitConflictsActivity.intent(this, conflicts, ownLabel, editIndex)
        conflictEditor.launch(intent)
    }

    private fun save() {
        if (readOnly) return
        val label = binding.labelInput.text.toString().trim()
        CustomTraits.validateLabel(label, catalog, editingId)?.let { error ->
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            return
        }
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
        setResult(Activity.RESULT_OK)
        finish()
    }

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

        /** 新增 / 编辑自定义项。 */
        fun intent(context: Context, traitId: String? = null, category: CustomTraitCategory? = null): Intent =
            Intent(context, CustomTraitEditActivity::class.java).apply {
                if (traitId != null) putExtra(EXTRA_TRAIT_ID, traitId)
                if (category != null) putExtra(EXTRA_CATEGORY, category.key)
            }

        /** 只读查看内置标签的系统配置。 */
        fun builtinIntent(context: Context, label: String): Intent =
            Intent(context, CustomTraitEditActivity::class.java)
                .putExtra(EXTRA_BUILTIN_LABEL, label)
    }
}
