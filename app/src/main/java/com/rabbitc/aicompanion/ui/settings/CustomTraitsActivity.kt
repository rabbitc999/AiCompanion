package com.rabbitc.aicompanion.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.companion.CustomTrait
import com.rabbitc.aicompanion.core.companion.CustomTraitCatalog
import com.rabbitc.aicompanion.core.companion.CustomTraitCategory
import com.rabbitc.aicompanion.core.companion.CustomTraits
import com.rabbitc.aicompanion.core.companion.CustomTraitsStore
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityCustomTraitsBinding
import com.rabbitc.aicompanion.ui.MetroInsets

/**
 * 自定义性格标签管理页。
 *
 * 五组标签各占一张卡：内置项和质量检查时的「系统标签」同一份常量，只读；
 * 自定义项长按进编辑页。用长按而不是点一下，是为了不让「浏览标签」误触进编辑，
 * 也和角色编辑页里「点芯片＝选中」的手势区分开。
 */
class CustomTraitsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCustomTraitsBinding
    private val editor = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        // 编辑页保存 / 删除后都回 OK，这里整页重铺，避免和缓存里的旧芯片对不上。
        if (result.resultCode == RESULT_OK) render()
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
        binding = ActivityCustomTraitsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }

        binding.addStyle.setOnClickListener { openAdd(CustomTraitCategory.STYLE) }
        binding.addDynamics.setOnClickListener { openAdd(CustomTraitCategory.DYNAMICS) }
        binding.addEmotion.setOnClickListener { openAdd(CustomTraitCategory.EMOTION) }
        binding.addExpression.setOnClickListener { openAdd(CustomTraitCategory.EXPRESSION) }
        binding.addSlider.setOnClickListener { openAdd(CustomTraitCategory.SLIDER) }

        render()
    }

    /** 每次进页面都从仓库重读，编辑页保存后走的是同一条路径。 */
    override fun onResume() {
        super.onResume()
        render()
    }

    /**
     * 根据当前状态刷新界面。
     * 状态集中渲染，避免多处零散更新导致不一致。
     */
    private fun render() {
        val catalog = CustomTraitsStore.load(this)
        bindGroup(
            binding.styleGroup, catalog, CustomTraitCategory.STYLE,
        )
        bindGroup(binding.dynamicsGroup, catalog, CustomTraitCategory.DYNAMICS)
        bindGroup(binding.emotionGroup, catalog, CustomTraitCategory.EMOTION)
        bindGroup(binding.expressionGroup, catalog, CustomTraitCategory.EXPRESSION)
        bindGroup(binding.sliderGroup, catalog, CustomTraitCategory.SLIDER)
    }

    /**
     * 绑定Group。
     *
     * @param group group
     * @param catalog catalog
     * @param category category
     */
    private fun bindGroup(
        group: ChipGroup,
        catalog: CustomTraitCatalog,
        category: CustomTraitCategory,
    ) {
        group.removeAllViews()
        // 内置在前、自定义在后；同名自定义项在 load() 里已被去重，不会出现两颗一样的芯片。
        com.rabbitc.aicompanion.core.companion.SystemTraits.options(category).forEach { label ->
            group.addView(tagRow(group, label, badge = "系统", builtin = true))
        }
        catalog.traits.filter { it.category == category }.forEach { trait ->
            group.addView(tagRow(group, trait.label, badge = "自定义", builtin = false, trait = trait))
        }
    }

    /**
     * 一颗标签 = 芯片 + 身份小卡片（「系统」/「自定义」）+ 自定义项专属删除按钮。
     *
     * 不用 chip 前缀区分身份——那样标签名本身就脏了，写进角色档案会和内置名对不上。
     * 自定义项点芯片直接进编辑页（不用长按，长按对触屏用户不直观）；内置项点开只读详情、
     * 没有删除按钮，系统配置改不了也删不掉。
     */
    private fun tagRow(
        parent: ChipGroup,
        label: String,
        badge: String,
        builtin: Boolean,
        trait: CustomTrait? = null,
    ): View {
        val row = layoutInflater.inflate(R.layout.item_manage_tag, parent, false)
        val chip = row.findViewById<Chip>(R.id.tagChip)
            .apply {
                id = android.view.View.generateViewId()
                text = label
                isCheckable = false
            }

        if (builtin) {
            chip.isCloseIconVisible = false
            chip.setOnClickListener {
                editor.launch(CustomTraitEditActivity.builtinIntent(this@CustomTraitsActivity, label))
            }
            chip.setOnLongClickListener {
                Toast.makeText(this@CustomTraitsActivity, "「$label」是内置标签，不能删除或修改", Toast.LENGTH_SHORT).show()
                true
            }
        } else {
            // 删除图标收在芯片内部，点它删、点芯片其余部分进编辑；外面不再挂圆框按钮。
            chip.isCloseIconVisible = true
            chip.setOnCloseIconClickListener { trait?.let { confirmDelete(it) } }
            chip.setOnClickListener {
                if (trait != null) {
                    editor.launch(CustomTraitEditActivity.intent(this@CustomTraitsActivity, trait.id))
                }
            }
        }
        return row
    }

    /**
     * 删除自定义标签前二次确认：标签可能已被角色勾选，删掉后那些角色会静默失去该项。
     * 后果不直观，所以按删除类操作的统一口径弹确认框。
     */
    private fun confirmDelete(trait: CustomTrait) {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除标签「${trait.label}」？")
            .setMessage("已选这个标签的角色会一并失去它，无法恢复。")
            .setPositiveButton("删除") { _, _ -> delete(trait) }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 删除数据。
     *
     * @param trait trait
     */
    private fun delete(trait: CustomTrait) {
        CustomTraitsStore.delete(this, trait.id)
        Toast.makeText(this, "已删除「${trait.label}」", Toast.LENGTH_SHORT).show()
        render()
    }

    /**
     * 打开Add。
     *
     * @param category category
     */
    private fun openAdd(category: CustomTraitCategory) {
        editor.launch(CustomTraitEditActivity.intent(this, null, category))
    }

    companion object {
        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @return Intent 类型结果
         */
        fun intent(context: Context): Intent =
            Intent(context, CustomTraitsActivity::class.java)
    }
}
