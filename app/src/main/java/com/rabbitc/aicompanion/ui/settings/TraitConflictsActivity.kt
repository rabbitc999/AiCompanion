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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
 *
 * 从「被指向的标签」反向跳来编辑时传 [EXTRA_LOCKED_TARGET]，目标 chip 锁定不可改，
 * 只让改原因——保住原声明的方向，避免从 A 进来却把 B→A 改成 A→C。
 */
class TraitConflictsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTraitConflictsBinding
    private lateinit var conflicts: MutableList<CustomConflict>
    private var index: Int = -1
    /** 非空表示这次只改原因，目标标签锁死为它，方向不能动。 */
    private var lockedTarget: String? = null

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityTraitConflictsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        conflicts = CustomTraits.decodeConflicts(intent.getStringExtra(EXTRA_CONFLICTS)).toMutableList()
        index = intent.getIntExtra(EXTRA_INDEX, -1)
        val ownLabel = intent.getStringExtra(EXTRA_OWN_LABEL).orEmpty()
        // 从别的标签跳过来编辑「B→A」这类声明时锁定目标，只能改原因，避免方向被改错。
        lockedTarget = intent.getStringExtra(EXTRA_LOCKED_TARGET)
        val editing = index in conflicts.indices
        val current = if (editing) conflicts[index] else null

        binding.title.text = when {
            lockedTarget != null -> "编辑矛盾原因"
            editing -> "编辑矛盾标签"
            else -> "添加矛盾标签"
        }
        binding.btnBack.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { save(ownLabel) }
        binding.btnDelete.visibility = if (editing) View.VISIBLE else View.GONE
        binding.btnDelete.setOnClickListener { confirmDelete() }
        binding.reasonInput.setText(current?.reason.orEmpty())

        buildTargets(ownLabel, current?.other)
    }

    /**
     * 对方标签候选：内置 + 全部自定义，排除自己和已被其它矛盾占用的标签。
     * 已被占用的不该再选一次——同一对标签重复声明只会让警告刷两遍。
     */
    private fun buildTargets(ownLabel: String, currentTarget: String?) {
        val locked = lockedTarget
        val candidates = if (locked != null) {
            // 锁定目标：只放这一片、选中且不可改，方向不会被改成别的标签。
            listOf(locked)
        } else {
            val taken = conflicts.filterIndexed { i, _ -> i != index }.map { it.other }.toSet()
            CustomTraits.allLabels(CustomTraitsStore.load(this))
                .filter { it != ownLabel && it !in taken }
                .ifEmpty { listOfNotNull(currentTarget) }
        }

        candidates.forEach { label ->
            val chip = (layoutInflater.inflate(R.layout.chip_qq, binding.targetGroup, false) as Chip).apply {
                id = View.generateViewId()
                text = label
                isChecked = label == (locked ?: currentTarget)
                isEnabled = locked == null
            }
            binding.targetGroup.addView(chip)
        }
    }

    /**
     * 保存数据到持久层。
     *
     * @param ownLabel own标签
     */
    private fun save(ownLabel: String) {
        val target = lockedTarget ?: run {
            val checkedId = binding.targetGroup.checkedChipId
            if (checkedId == View.NO_ID) {
                Toast.makeText(this, "选一个和它矛盾的标签", Toast.LENGTH_SHORT).show()
                return
            }
            binding.targetGroup.findViewById<Chip>(checkedId).text.toString()
        }
        if (target == ownLabel) {
            Toast.makeText(this, "标签不能和自己矛盾", Toast.LENGTH_SHORT).show()
            return
        }
        val reason = binding.reasonInput.text.toString().trim()
        val conflict = CustomConflict(target, reason)
        if (index in conflicts.indices) conflicts[index] = conflict else conflicts += conflict
        finishWith(conflicts)
    }

    /** 删除这条矛盾声明前二次确认：删掉后这两个标签间不再提示冲突。 */
    private fun confirmDelete() {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除这条矛盾声明？")
            .setMessage("删除后这两个标签之间不再提示冲突。")
            .setPositiveButton("删除") { _, _ -> delete() }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 删除数据。
     */
    private fun delete() {
        if (index !in conflicts.indices) return
        conflicts.removeAt(index)
        finishWith(conflicts)
    }

    /**
     * finishWith相关处理。
     *
     * @param list 列表
     */
    private fun finishWith(list: List<CustomConflict>) {
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_CONFLICTS, CustomTraits.encodeConflicts(list)))
        finish()
    }

    companion object {
        private const val EXTRA_CONFLICTS = "conflicts"
        private const val EXTRA_OWN_LABEL = "own_label"
        private const val EXTRA_INDEX = "index"
        private const val EXTRA_LOCKED_TARGET = "locked_target"

        /**
         * [editIndex] 为 -1 表示新增一条，否则替换列表里这一条。
         * [lockedTarget] 非空时目标标签锁定、只改原因，用于从被指向的标签反向跳来编辑。
         */
        fun intent(
            context: Context,
            conflicts: List<CustomConflict>,
            ownLabel: String,
            editIndex: Int = -1,
            lockedTarget: String? = null,
        ): Intent = Intent(context, TraitConflictsActivity::class.java).apply {
            putExtra(EXTRA_CONFLICTS, CustomTraits.encodeConflicts(conflicts))
            putExtra(EXTRA_OWN_LABEL, ownLabel)
            putExtra(EXTRA_INDEX, editIndex)
            if (lockedTarget != null) putExtra(EXTRA_LOCKED_TARGET, lockedTarget)
        }

        /**
         * 读取结果。
         *
         * @param data data
         * @return List<CustomConflict> 类型结果
         */
        fun readResult(data: Intent?): List<CustomConflict> =
            CustomTraits.decodeConflicts(data?.getStringExtra(EXTRA_CONFLICTS))
    }
}
