package com.rabbitc.aicompanion.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.companion.CustomConflict
import com.rabbitc.aicompanion.core.companion.CustomTraits
import com.rabbitc.aicompanion.core.companion.CustomTraitsStore
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityTraitConflictsBinding
import com.rabbitc.aicompanion.ui.AutoSaveText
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
 * 不设「保存」按钮：选目标或改原因即自动回传整份列表，退出页面时补写最后一笔。
 */
class TraitConflictsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTraitConflictsBinding
    private lateinit var conflicts: MutableList<CustomConflict>
    private var index: Int = -1
    /** 非空表示这次只改原因，目标标签锁死为它，方向不能动。 */
    private var lockedTarget: String? = null
    /**
     * 本条在整份列表里的位置；新增时初始为 -1，首次自动保存追加后回填下标，
     * 否则用户连续改原因会把同一条矛盾重复追加进列表。
     */
    private var savedIndex: Int = -1
    /** 回填文本与 chip 选中态期间屏蔽监听器，避免初始赋值触发一次无意义回传。 */
    private var loading = true
    private val autoSave = AutoSaveText(lifecycleScope, enabled = { !loading }) { autoSaveResult() }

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
        binding.btnDelete.visibility = if (editing) View.VISIBLE else View.GONE
        binding.btnDelete.setOnClickListener { confirmDelete() }
        binding.reasonInput.setText(current?.reason.orEmpty())

        buildTargets(ownLabel, current?.other)
        // ---- 控件绑定 ----
        // 回填与初始勾选完成后才解除 loading，避免程序化赋值把原矛盾当作新改动回传。
        savedIndex = index
        loading = false
        autoSave.watch(binding.reasonInput)
        binding.targetGroup.setOnCheckedStateChangeListener { _, _ -> autoSave.trigger() }
    }

    /**
     * 退出前补写最后一笔未落盘的改动：防抖计时可能还没到期，
     * 由 [AutoSaveText.flush] 的独立作用域把最新整份列表回传给调用方。
     */
    override fun onPause() {
        autoSave.flush()
        super.onPause()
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

    // ---- 自动保存回传 ----
    /**
     * 自动保存当前这条矛盾并把整份列表回传给调用方；不 finish。
     * 目标还没选、或选了自己时静默等待，不打断输入。
     */
    private fun autoSaveResult() {
        val ownLabel = intent.getStringExtra(EXTRA_OWN_LABEL).orEmpty()
        val target = lockedTarget ?: run {
            val checkedId = binding.targetGroup.checkedChipId
            if (checkedId == View.NO_ID) return
            binding.targetGroup.findViewById<Chip>(checkedId).text.toString()
        }
        if (target == ownLabel) {
            binding.reasonInput.error = "标签不能和自己矛盾"
            return
        }
        binding.reasonInput.error = null
        val conflict = CustomConflict(target, binding.reasonInput.text.toString().trim())
        // 新增条目首次成功后记下下标，后续改原因走替换，避免反复防抖触发重复追加。
        if (savedIndex in conflicts.indices) {
            conflicts[savedIndex] = conflict
        } else {
            conflicts += conflict
            savedIndex = conflicts.lastIndex
        }
        // 不 finish：整份列表通过 result 持续回传，调用方在编辑期间与 onPause 时都能拿到最新值。
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_CONFLICTS, CustomTraits.encodeConflicts(conflicts)))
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
        if (savedIndex !in conflicts.indices) return
        conflicts.removeAt(savedIndex)
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_CONFLICTS, CustomTraits.encodeConflicts(conflicts)))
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
