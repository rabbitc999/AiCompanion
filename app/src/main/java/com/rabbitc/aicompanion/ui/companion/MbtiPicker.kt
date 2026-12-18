package com.rabbitc.aicompanion.ui.companion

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
import com.rabbitc.aicompanion.core.companion.Mbti

/**
 * MBTI 人格类型选择：一组芯片 +「自定义」时的输入框。
 *
 * 和 [GenderPicker] 同一套做法——只统一行为，芯片外观交给调用方的 [makeChip]。
 * 状态只有一份：**存储值那串字符串**（空 / `INTJ` / `CUSTOM:3w5`）。
 * 芯片文案与选中态都由它推出来，不存在「界面选了自定义、存的还是旧值」这种两份状态打架。
 */
object MbtiPicker {

    /**
     * 铺一组 MBTI 芯片：无 + 16 型 + 自定义。
     *
     * @param current 当前存储值（空串 = 无）
     * @param makeChip 造一颗芯片（外观由调用方决定，文字用传入的 label）
     * @param onPicked 用户改动后的新存储值；点「自定义」且填了内容才会回调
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
        val chips = ArrayList<Chip>(Mbti.TYPES.size + 2)

        // 无 + 16 型 + 自定义；每项都记下自己代表的「选项」，sync 时据此算文案和选中态。
        val options = listOf(Mbti.NONE) + Mbti.TYPES + listOf(Mbti.CUSTOM_PREFIX)
        options.forEach { option ->
            val chip = makeChip(labelOf(option, raw))
            chip.setOnClickListener {
                pick(activity, option, raw) { value ->
                    raw = value
                    sync(chips, options, raw)
                    onPicked(value)
                }
            }
            chips.add(chip)
            group.addView(chip)
        }
        sync(chips, options, raw)
    }

    /** 芯片文案：自定义填过就显示填的内容；「无」那颗固定显示「无」。 */
    private fun labelOf(option: String, raw: String): String = when (option) {
        Mbti.CUSTOM_PREFIX -> Mbti.customText(raw).ifEmpty { "自定义" }
        Mbti.NONE -> "无"
        else -> option
    }

    /** 选中态随存储值重算：自定义填了文字后，16 型那颗要取消勾选。 */
    private fun sync(chips: List<Chip>, options: List<String>, raw: String) {
        val currentKey = when {
            Mbti.isCustom(raw) -> Mbti.CUSTOM_PREFIX
            Mbti.isNone(raw) -> Mbti.NONE
            else -> raw.trim().uppercase()
        }
        chips.forEachIndexed { index, chip ->
            chip.text = labelOf(options[index], raw)
            chip.isChecked = options[index] == currentKey
        }
    }

    /** 点芯片：无 / 标准型直接选；自定义要先问一句。已经选中的再点一下不重复回调。 */
    private fun pick(activity: Activity, option: String, raw: String, done: (String) -> Unit) {
        if (option == Mbti.CUSTOM_PREFIX) {
            askCustom(activity, raw, done)
            return
        }
        val value = if (option == Mbti.NONE) Mbti.NONE else option
        if (value == raw.trim()) return
        done(value)
    }

    /**
     * 「自定义」的输入框。
     *
     * 填过内容时预填出来方便改；留空确认则不改动当前设定，免得存成空的 `CUSTOM:`——
     * 那会让 prompt 里出现「人格类型：」这种半截句子。
     */
    private fun askCustom(activity: Activity, raw: String?, done: (String) -> Unit) {
        val density = activity.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val input = EditText(activity).apply {
            hint = "例如：3w5、INTP 5w4"
            setText(Mbti.customText(raw))
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(Mbti.CUSTOM_MAX))
            setSingleLine(true)
        }
        val box = FrameLayout(activity).apply {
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
            .setTitle("自定义人格类型")
            .setMessage(
                "写几个字描述 Ta 的人格类型，最多 ${Mbti.CUSTOM_MAX} 个字。" +
                    "支持 3w5、INTP 5w4 这类进阶写法，会作为设定告诉 AI。",
            )
            .setView(box)
            .setPositiveButton("好") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) {
                    Toast.makeText(activity, "没填内容，按原来的设置", Toast.LENGTH_SHORT).show()
                } else {
                    done(Mbti.encode(text))
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }
}
