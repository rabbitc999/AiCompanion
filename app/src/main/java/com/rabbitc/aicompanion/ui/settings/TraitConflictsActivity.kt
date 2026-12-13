package com.rabbitc.aicompanion.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.Chip
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.companion.CustomConflict
import com.rabbitc.aicompanion.core.companion.CustomTraits
import com.rabbitc.aicompanion.core.companion.CustomTraitsStore
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityTraitConflictsBinding
import com.rabbitc.aicompanion.ui.MetroInsets

/**
 * 单条「和谁矛盾 + 为什么」的编辑页。
 *
 * 一次只编辑一条，对方标签从性格列表里单选（不是手动输入，也不是多选）：
 * 矛盾声明是有方向的——「我」和「某标签」冲突，选一个就够，多选会分不清是哪一对。
 * 列表整体仍由调用方持有并以 JSON 往返，本页只替换/新增/删除一条后把整份交回去，
 * 这样新增标签还没落库、没有 id 时也能先把矛盾配好。
 */
class TraitConflictsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTraitConflictsBinding
    private lateinit var conflicts: MutableList<CustomConflict>
    private var index: Int = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityTraitConflictsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        conflicts = CustomTraits.decodeConflicts(intent.getStringExtra(EXTRA_CONFLICTS)).toMutableList()
        index = intent.getIntExtra(EXTRA_INDEX, -1)
        val ownLabel = intent.getStringExtra(EXTRA_OWN_LABEL).orEmpty()
        val editing = index in conflicts.indices
        val current = if (editing) conflicts[index] else null

        binding.title.text = if (editing) "编辑矛盾标签" else "添加矛盾标签"
        binding.btnBack.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { save(ownLabel) }
        binding.btnDelete.visibility = if (editing) View.VISIBLE else View.GONE
        binding.btnDelete.setOnClickListener { delete() }
        binding.reasonInput.setText(current?.reason.orEmpty())

        buildTargets(ownLabel, current?.other)
    }

    /**
     * 对方标签候选：内置 + 全部自定义，排除自己和已被其它矛盾占用的标签。
     * 已被占用的不该再选一次——同一对标签重复声明只会让警告刷两遍。
     */
    private fun buildTargets(ownLabel: String, currentTarget: String?) {
        val taken = conflicts.filterIndexed { i, _ -> i != index }.map { it.other }.toSet()
        val candidates = CustomTraits.allLabels(CustomTraitsStore.load(this))
            .filter { it != ownLabel && it !in taken }
            .ifEmpty { listOfNotNull(currentTarget) }

        candidates.forEach { label ->
            val chip = (layoutInflater.inflate(R.layout.chip_qq, binding.targetGroup, false) as Chip).apply {
                id = View.generateViewId()
                text = label
                isChecked = label == currentTarget
            }
            binding.targetGroup.addView(chip)
        }
    }

    private fun save(ownLabel: String) {
        val checkedId = binding.targetGroup.checkedChipId
        if (checkedId == View.NO_ID) {
            Toast.makeText(this, "选一个和它矛盾的标签", Toast.LENGTH_SHORT).show()
            return
        }
        val target = binding.targetGroup.findViewById<Chip>(checkedId).text.toString()
        if (target == ownLabel) {
            Toast.makeText(this, "标签不能和自己矛盾", Toast.LENGTH_SHORT).show()
            return
        }
        val reason = binding.reasonInput.text.toString().trim()
        val conflict = CustomConflict(target, reason)
        if (index in conflicts.indices) conflicts[index] = conflict else conflicts += conflict
        finishWith(conflicts)
    }

    private fun delete() {
        if (index !in conflicts.indices) return
        conflicts.removeAt(index)
        finishWith(conflicts)
    }

    private fun finishWith(list: List<CustomConflict>) {
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_CONFLICTS, CustomTraits.encodeConflicts(list)))
        finish()
    }

    companion object {
        private const val EXTRA_CONFLICTS = "conflicts"
        private const val EXTRA_OWN_LABEL = "own_label"
        private const val EXTRA_INDEX = "index"

        /** [editIndex] 为 -1 表示新增一条，否则替换列表里这一条。 */
        fun intent(
            context: Context,
            conflicts: List<CustomConflict>,
            ownLabel: String,
            editIndex: Int = -1,
        ): Intent = Intent(context, TraitConflictsActivity::class.java)
            .putExtra(EXTRA_CONFLICTS, CustomTraits.encodeConflicts(conflicts))
            .putExtra(EXTRA_OWN_LABEL, ownLabel)
            .putExtra(EXTRA_INDEX, editIndex)

        fun readResult(data: Intent?): List<CustomConflict> =
            CustomTraits.decodeConflicts(data?.getStringExtra(EXTRA_CONFLICTS))
    }
}
