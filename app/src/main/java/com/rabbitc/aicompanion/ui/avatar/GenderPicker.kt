package com.rabbitc.aicompanion.ui.avatar

import android.app.Activity
import android.text.InputFilter
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R

/**
 * 性别选择：一组芯片 + 「自定义」时的输入框。
 *
 * 三处都要这四颗芯片（设置页「我的性别」、角色编辑、关系页），三处的样式虽然一样，
 * 构造芯片的方式却不同（有的用 `newChip`，有的直接 inflate `chip_qq`），
 * 所以这里只统一**行为**，外观交给调用方传进来的 [makeChip]。
 *
 * 状态只有一份：**存储值那串字符串**（`"MALE"` / `"CUSTOM:非二元"` / 空）。芯片文案与选中态
 * 都由它推出来，不存在「界面选了自定义、存进去的还是旧的」这种两份状态打架的情况。
 */
object GenderPicker {

    /**
     * 芯片上显示的字。
     *
     * 「自定义」这颗不写死成「自定义」：填过内容就直接显示用户自己写的字
     * （`非二元`、`跨性别`），否则用户填完之后芯片上还是「自定义」，等于没填。
     */
    fun chipLabel(gender: Gender, raw: String?): String =
        if (gender == Gender.CUSTOM) {
            Gender.customText(raw).ifEmpty { gender.label }
        } else {
            gender.label
        }

    /**
     * 铺一组性别芯片。
     *
     * @param current 当前存储值（可能是空串 = 没设过，按「秘密」显示）
     * @param makeChip 造一颗芯片（外观由调用方决定，文字用传入的 label）
     * @param onPicked 用户改动后的**新存储值**；点「自定义」且填了内容才会回调
     */
    fun bind(
        activity: Activity,
        group: ChipGroup,
        current: String?,
        makeChip: (String) -> Chip,
        onPicked: (String) -> Unit,
    ) {
        group.removeAllViews()
        var raw = current.orEmpty()
        val chips = ArrayList<Chip>(Gender.entries.size)

        /**
         * 同步相关处理。
         */
        fun sync() {
            chips.forEachIndexed { index, chip ->
                val gender = Gender.entries[index]
                chip.text = chipLabel(gender, raw)
                chip.isChecked = gender == Gender.fromKey(raw)
            }
        }

        Gender.entries.forEach { gender ->
            val chip = makeChip(chipLabel(gender, raw))
            chip.setOnClickListener {
                pick(activity, gender, raw) { value ->
                    raw = value
                    sync()
                    onPicked(value)
                }
            }
            chips.add(chip)
            group.addView(chip)
        }
        sync()
    }

    /** 点芯片：三项是直接选；「自定义」要先问一句。 */
    private fun pick(activity: Activity, gender: Gender, raw: String, done: (String) -> Unit) {
        if (gender != Gender.CUSTOM) {
            // 已经选中的那颗再点一下不应该写库（三处都会重新渲染，白跑一趟）
            if (Gender.fromKey(raw) == gender) return
            done(gender.name)
            return
        }
        askCustom(activity, raw, done)
    }

    /**
     * 「自定义」的输入框。
     *
     * 填过内容时预填出来，方便修改而不是重打一遍；留空确认则**不改动**当前设定，
     * 免得把「自定义」写成一个空字符串——那会让 prompt 里出现「你的性别：（）」。
     */
    private fun askCustom(activity: Activity, raw: String?, done: (String) -> Unit) {
        val density = activity.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val input = EditText(activity).apply {
            hint = "比如：非二元、跨性别"
            setText(Gender.customText(raw))
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(Gender.CUSTOM_MAX))
            setSingleLine(true)
        }
        val box = FrameLayout(activity).apply {
            // 对话框的默认左内边距由 Material 给，这里只补一点点上方留白，
            // 让输入框不要贴着标题（setView 的容器不吃 dialog 的 content padding）
            setPadding(pad, pad / 4, pad, 0)
            addView(
                input,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        MaterialAlertDialogBuilder(activity, R.style.Theme_Companion_Dialog)
            .setTitle("自定义性别")
            .setMessage(
                "写几个字说明你的性别。它会作为设定告诉 AI，也显示在这一页上，最多 " +
                    "${Gender.CUSTOM_MAX} 个字。",
            )
            .setView(box)
            .setPositiveButton("好") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) {
                    Toast.makeText(activity, "没填内容，按原来的设置", Toast.LENGTH_SHORT).show()
                } else {
                    done(Gender.encode(Gender.CUSTOM, text))
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }
}
