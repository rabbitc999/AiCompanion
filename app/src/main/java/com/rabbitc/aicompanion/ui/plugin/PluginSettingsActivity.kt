package com.rabbitc.aicompanion.ui.plugin

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.materialswitch.MaterialSwitch
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.rabbitc.aicompanion.CompanionApp
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.plugin.PluginManifest
import com.rabbitc.aicompanion.core.plugin.PluginSettingDef
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityPluginSettingsBinding
import com.rabbitc.aicompanion.databinding.ItemPluginSettingBinding
import com.rabbitc.aicompanion.ui.AutoSaveText
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 插件设置页：每个一级标题一张卡片，空标题不显示标题行。
 *
 * 支持九种类型：bool / secret / image / text / number / date / dateTime / time / choice。
 * 日期时间用系统选择器，避免手输格式错误；图片先复制进 filesDir，绝不持久化 content://。
 * secret 项掩码输入，自动保存后只回显"已配置"，明文不落库也不进日志。
 * 不设「保存」按钮：每项改动即落库，退出页面时补写最后一笔。
 */
class PluginSettingsActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPluginSettingsBinding
    private val manager by lazy { (application as CompanionApp).pluginManager }
    private lateinit var pluginId: String
    private val fields = mutableListOf<Field>()
    // ---- 自动保存状态 ----
    /** 每个可编辑字段各自的防抖保存器；退出时统一 flush，互不重置对方的计时。 */
    private val pendingSaves = mutableListOf<AutoSaveText>()
    /** 渲染回填期间屏蔽监听器，避免程序化 setText / isChecked 写回旧值。 */
    private var loading = true
    private var pendingImage: Field? = null

    private val imagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val field = pendingImage ?: return@registerForActivityResult
        pendingImage = null
        if (uri != null) savePickedImage(field, uri)
    }

    companion object {
        const val EXTRA_PLUGIN_ID = "plugin_id"
        private const val MAX_IMAGE_BYTES = 5 * 1024 * 1024
        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param pluginId 插件Id
         * @return Intent 类型结果
         */
        fun intent(context: Context, pluginId: String): Intent =
            Intent(context, PluginSettingsActivity::class.java).putExtra(EXTRA_PLUGIN_ID, pluginId)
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
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityPluginSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padRoot(binding.root)
        MetroInsets.padHead(binding.headBar)
        pluginId = intent.getStringExtra(EXTRA_PLUGIN_ID).orEmpty()
        binding.btnBack.setOnClickListener { finish() }
        render()
    }

    /**
     * 退出前逐个补写还没到防抖时机的字段改动。
     * 每个字段有独立的 [AutoSaveText]，只 flush 仍有待写任务的那些，不会互相重置计时。
     */
    override fun onPause() {
        pendingSaves.forEach { it.flush() }
        super.onPause()
    }

    /**
     * 根据当前状态刷新界面。
     * 状态集中渲染，避免多处零散更新导致不一致。
     */
    private fun render() {
        lifecycleScope.launch {
            val manifest = manager.manifestOf(pluginId) ?: run {
                Toast.makeText(this@PluginSettingsActivity, "插件不存在", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            val values = manager.settingsOf(pluginId)
            // 重铺前清掉旧防抖器并关掉监听：旧视图即将移除，不能在退出 flush 时再写库，
            // 也不能让回填用的 setText / isChecked 触发保存。
            loading = true
            fields.clear()
            pendingSaves.clear()
            binding.settingsContainer.removeAllViews()
            renderSections(manifest, values)
            loading = false
        }
    }

    /** 一级标题分卡；扁平设置整体是一张无标题卡；空标题不渲染标题行。 */
    private fun renderSections(manifest: PluginManifest, values: Map<String, String>) {
        val sections = manifest.settings.filter { it.isSection }
        val loose = manifest.settings.filterNot { it.isSection }
        if (sections.isEmpty()) {
            addCard("", loose, values)
            return
        }
        sections.forEach { section -> addCard(section.section, section.items, values) }
        if (loose.isNotEmpty()) addCard("", loose, values)
    }

    /**
     * addCard相关处理。
     *
     * @param title 标题
     * @param defs defs
     * @param values values
     */
    private fun addCard(title: String, defs: List<PluginSettingDef>, values: Map<String, String>) {
        val card = LinearLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            val h = resources.getDimensionPixelSize(R.dimen.card_padding_h)
            val t = resources.getDimensionPixelSize(R.dimen.card_padding_top)
            val b = resources.getDimensionPixelSize(R.dimen.card_padding_bottom)
            setPadding(h, t, h, b)
            (layoutParams as LinearLayout.LayoutParams).bottomMargin =
                resources.getDimensionPixelSize(R.dimen.card_space)
        }
        if (title.isNotBlank()) {
            val label = TextView(this).apply {
                text = title
                setTextColor(resolveAttr(R.attr.mcAccentDeep))
                textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(0, 0, 0, resources.getDimensionPixelSize(R.dimen.gap_10))
            }
            card.addView(label)
        }
        var added = 0
        /**
         * walk相关处理。
         *
         * @param items items
         */
        fun walk(items: List<PluginSettingDef>) {
            items.forEach { def ->
                when {
                    def.isGroup -> {
                        if (def.group.isNotBlank()) {
                            val groupLabel = TextView(this).apply {
                                text = def.group
                                setTextColor(resolveAttr(R.attr.mcAccentDeep))
                                textSize = 13f
                                setPadding(0, resources.getDimensionPixelSize(R.dimen.gap_8), 0, 0)
                            }
                            card.addView(groupLabel)
                        }
                        walk(def.items)
                    }
                    def.key.isNotBlank() -> {
                        if (added > 0) {
                            val divider = View(this).apply {
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, 1
                                )
                                setBackgroundColor(resolveColor(R.color.qq_line))
                            }
                            card.addView(divider)
                        }
                        addField(def, values[def.key] ?: def.default, card)
                        added++
                    }
                }
            }
        }
        walk(defs)
        if (added > 0) binding.settingsContainer.addView(card)
    }

    /**
     * add字段相关处理。
     *
     * @param def def
     * @param value 值
     * @param card card
     */
    private fun addField(def: PluginSettingDef, value: String, card: LinearLayout) {
        val row = ItemPluginSettingBinding.inflate(LayoutInflater.from(this), card, false)
        row.settingLabel.text = def.label.ifBlank { def.key }
        val field = Field(def, row, value)
        when (def.type) {
            "bool" -> {
                row.settingValue.isVisible = false
                row.settingBool.isVisible = true
                row.settingBool.isChecked = value == "true" || (value.isBlank() && def.default == "true")
                row.settingBool.setOnCheckedChangeListener { _, _ ->
                    if (!loading) saveField(field)
                }
            }
            "secret" -> {
                row.settingValue.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                row.settingValue.setText("")
                row.settingValue.hint = if (value.startsWith("ks:")) "已配置（留空不改）" else "未配置"
            }
            "number" -> row.settingValue.inputType =
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            "date", "dateTime", "time" -> {
                row.settingValue.isFocusable = false
                row.settingValue.setText(value.ifBlank { "未设置" })
                row.settingPick.isVisible = true
                row.settingPick.setOnClickListener { showPicker(field) }
            }
            "image" -> {
                row.settingValue.isFocusable = false
                row.settingValue.setText(if (value.isBlank()) "未选择" else File(value).name)
                row.settingImagePick.isVisible = true
                row.settingImagePick.setOnClickListener {
                    pendingImage = field
                    imagePicker.launch("image/*")
                }
                showImagePreview(field, value)
            }
            "choice", "enum" -> {
                row.settingValue.isFocusable = false
                row.settingValue.isVisible = false
                row.settingChipScroll.isVisible = true
                bindChips(field, row.settingChips)
            }
            else -> row.settingValue.setText(value)
        }
        // ---- 字段绑定与防抖 ----
        // 文本 / 密钥 / 数字框逐字段各建一个防抖器：改 A 不会重置 B 的待写任务；
        // 日期、图片、choice 由各自回调立即落库，不需要防抖器。
        when (def.type) {
            "secret", "text", "string", "number", "int" -> {
                val saver = AutoSaveText(
                    scope = lifecycleScope,
                    enabled = { !loading },
                ) { saveField(field) }
                saver.watch(row.settingValue)
                pendingSaves += saver
            }
        }
        card.addView(row.root)
        fields += field
    }

    /**
     * 绑定Chips。
     *
     * @param field field
     * @param group group
     */
    private fun bindChips(field: Field, group: ChipGroup) {
        val selected = field.value.split(',').filter { it.isNotBlank() }.toSet()
        val checkedColor = resolveAttr(R.attr.mcAccentSoft)
        // 未选中必须是中性色：之前用 mcBubble（主题粉/蓝浮层色），三个空 chip 会糊成粉色块。
        // 不走 android.R.attr.textColorPrimary：resolveAttr 只能拿直接颜色，
        // attr 指向 ColorStateList 时会把资源 id 当 ARGB，未选中 chip 的文字就透明了。
        val normalText = resolveColor(R.color.qq_text)
        val outline = Color.argb(
            70, Color.red(normalText), Color.green(normalText), Color.blue(normalText),
        )
        val checkedText = resolveAttr(R.attr.mcAccentDeep)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), IntArray(0))
        val bg = android.content.res.ColorStateList(
            states, intArrayOf(checkedColor, Color.TRANSPARENT),
        )
        val stroke = android.content.res.ColorStateList(
            states, intArrayOf(Color.TRANSPARENT, outline),
        )
        val fg = android.content.res.ColorStateList(states, intArrayOf(checkedText, normalText))
        group.isSingleSelection = !field.def.multiple
        // option 支持 "显示文本|存储值"：界面显示中文，落库/传给 Lua 的是英文值。
        val options = field.def.options.map { option ->
            val label = option.substringBefore('|', option)
            val value = option.substringAfter('|', option)
            label to value
        }
        group.setOnCheckedChangeListener(null)
        group.removeAllViews()
        options.forEach { (label, value) ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = label
                isCheckable = true
                isChecked = value in selected
                isCheckedIconVisible = false
                chipBackgroundColor = bg
                chipStrokeColor = stroke
                chipStrokeWidth = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 1f, resources.displayMetrics,
                )
                setTextColor(fg)
            }
            group.addView(chip)
        }
        group.setOnCheckedChangeListener { _, _ ->
            field.value = options.indices.mapNotNull { i ->
                val chip = group.getChildAt(i) as? Chip
                if (chip?.isChecked == true) options[i].second else null
            }.joinToString(",")
            if (!loading) saveField(field)
        }
    }

    /**
     * 显示Picker。
     *
     * @param field field
     */
    private fun showPicker(field: Field) {
        val fmt = when (field.def.type) {
            "date" -> SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            "dateTime" -> SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            else -> SimpleDateFormat("HH:mm", Locale.getDefault())
        }
        val cal = Calendar.getInstance().apply {
            runCatching { time = fmt.parse(field.value) ?: Date() }
        }
        if (field.def.type == "time") {
            TimePickerDialog(this, { _, h, m ->
                field.value = String.format(Locale.getDefault(), "%02d:%02d", h, m)
                field.binding.settingValue.setText(field.value)
                saveField(field)
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
            return
        }
        DatePickerDialog(this, { _, y, m, d ->
            if (field.def.type == "date") {
                field.value = String.format(Locale.getDefault(), "%04d-%02d-%02d", y, m + 1, d)
                field.binding.settingValue.setText(field.value)
                saveField(field)
            } else {
                val hour = cal.get(Calendar.HOUR_OF_DAY)
                val minute = cal.get(Calendar.MINUTE)
                TimePickerDialog(this, { _, hh, mm ->
                    field.value = String.format(
                        Locale.getDefault(), "%04d-%02d-%02d %02d:%02d", y, m + 1, d, hh, mm
                    )
                    field.binding.settingValue.setText(field.value)
                    saveField(field)
                }, hour, minute, true).show()
            }
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    /**
     * 保存Picked图片。
     *
     * @param field field
     * @param uri 资源 URI
     */
    private fun savePickedImage(field: Field, uri: Uri) {
        val dir = File(filesDir, "plugin-images").apply { mkdirs() }
        val safeKey = field.def.key.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val dest = File(dir, "${pluginId}_$safeKey")
        runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    val bytes = input.readBytes()
                    if (bytes.size > MAX_IMAGE_BYTES) error("图片超过 5MB")
                    output.write(bytes)
                }
            } ?: error("无法读取图片")
            field.value = dest.absolutePath
            field.binding.settingValue.setText(dest.name)
            showImagePreview(field, field.value)
            saveField(field)
        }.onFailure {
            Toast.makeText(this, "图片保存失败：${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 显示图片预览。
     *
     * @param field field
     * @param path 路径
     */
    private fun showImagePreview(field: Field, path: String) {
        if (path.isBlank() || !File(path).isFile) return
        val bitmap = BitmapFactory.decodeFile(path) ?: return
        field.binding.settingImage.apply {
            isVisible = true
            setImageBitmap(bitmap)
        }
    }

    // ---- 单项落库 ----
    /**
     * 单项自动保存到持久层；失败时 Toast 提示，不关闭页面。
     * 只写触发改动的这一项，避免防抖期间把别的字段的半成品一起覆盖掉。
     */
    private fun saveField(field: Field) {
        lifecycleScope.launch {
            val value = field.currentValue()
            // secret 留空 = 不改，避免把"已配置"的掩码覆盖成空串
            if (field.def.type == "secret" && value.isBlank() &&
                field.binding.settingValue.hint?.toString()?.contains("已配置") == true
            ) return@launch
            val result = manager.setSetting(pluginId, field.def.key, value)
            // 单项失败不 finish：用户可能仍在改其它项，退出时由 onPause 兜底补写。
            if (result.isFailure) {
                Toast.makeText(
                    this@PluginSettingsActivity,
                    "${field.def.label} 保存失败：${result.exceptionOrNull()?.message}",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    /**
     * 解析Attr。
     *
     * @param attr attr
     * @return Int 类型结果
     */
    private fun resolveAttr(attr: Int): Int {
        val tv = TypedValue()
        return if (theme.resolveAttribute(attr, tv, true)) tv.data else resolveColor(R.color.qq_text)
    }

    /**
     * 解析颜色。
     *
     * @param colorRes 颜色Res
     * @return Int 类型结果
     */
    private fun resolveColor(colorRes: Int): Int =
        androidx.core.content.ContextCompat.getColor(this, colorRes)

    /**
     * Field 类。
     */
    private class Field(
        val def: PluginSettingDef,
        val binding: ItemPluginSettingBinding,
        initial: String,
    ) {
        var value: String = initial
        /**
         * currentValue相关处理。
         * @return String 类型结果
         */
        fun currentValue(): String = when (def.type) {
            "bool" -> (binding.settingBool as MaterialSwitch).isChecked.toString()
            "secret", "text", "string", "number", "int" -> binding.settingValue.text.toString()
            else -> value
        }
    }

}
