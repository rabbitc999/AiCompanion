package com.rabbitc.aicompanion.ui.companion

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.companion.CompanionDuplicator
import com.rabbitc.aicompanion.core.companion.CustomTraitCatalog
import com.rabbitc.aicompanion.core.companion.CustomTraitsStore
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.export.CharacterTransfer
import com.rabbitc.aicompanion.core.relation.AffinityTier
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityCompanionDuplicateBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/**
 * 复制角色独立页。
 *
 * 从聊天设置「复制这个角色」进来：名字 / 关系类型 / 好感度默认继承原角色，都能在这里改；
 * 「复制记忆」总开关决定要不要整包带走聊天记忆、画像、关系历史（聊天消息永远不带）。
 *
 * 之所以不做成弹窗：要填的东西不少（输入 + 滑杆 + 芯片 + 开关），一屏滚动比弹窗好操作；
 * 而且这页是「复制前最后一次编辑机会」，保存即落库，不设二次确认。
 */
class CompanionDuplicateActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCompanionDuplicateBinding
    private lateinit var db: AppDatabase

    private val companionId: Long by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }
    private val importUriString: String? by lazy { intent.getStringExtra(EXTRA_IMPORT_URI) }
    private val exportMode: Boolean by lazy { intent.getBooleanExtra(EXTRA_EXPORT_MODE, false) }
    private var source: CompanionEntity? = null
    private var profile: RelationProfile = RelationProfile()
    private var saving = false

    /** 导出模式：待写入的 JSON；等系统文件选择器回来才落盘。 */
    private var pendingExportJson: String? = null
    private val exportSaver = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> writeExport(uri) }

    /** 导入模式（从角色 JSON 文件导入）的解析结果；保存时才真正落库。 */
    private var importFile: CharacterTransfer.CharacterExportFile? = null
    private var importPersonality: JsonObject? = null
    private var importCatalog: CustomTraitCatalog? = null
    private var importCreatedTraits: List<String> = emptyList()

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

        binding = ActivityCompanionDuplicateBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)

        MetroInsets.padHead(binding.headBar)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, maxOf(bars.bottom, ime))
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { save() }
        // 导出模式专用开关：不继承时禁用对应输入；复制/导入模式这两个开关是 gone 的
        binding.inheritNameSwitch.setOnCheckedChangeListener { _, checked ->
            binding.nameInput.isEnabled = checked
        }
        binding.inheritRelationSwitch.setOnCheckedChangeListener { _, checked ->
            setRelationControlsEnabled(checked)
        }

        binding.affinitySlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) binding.affinityBig.text = value.toInt().toString()
        }

        load()
    }

    /** 从数据源加载数据；导入模式读取 JSON 文件并预处理自定义性格。 */
    private fun load() {
        lifecycleScope.launch {
            if (importUriString != null) {
                loadImport()
                return@launch
            }
            val comp = withContext(Dispatchers.IO) { db.companionDao().getById(companionId) }
            if (comp == null) {
                Toast.makeText(this@CompanionDuplicateActivity, "这个角色已经不在了", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            source = comp
            profile = RelationCodec.read(comp.personalityJson)

            binding.nameInput.setText(comp.name)
            binding.nameInput.setSelection(binding.nameInput.text?.length ?: 0)
            // 关系档案里的好感度可能是老数据推导值，这里统一按 profile 的真实值回填
            binding.affinitySlider.value = profile.affinity.toFloat()
            binding.affinityBig.text = profile.affinity.toString()
            renderKinds()
            if (exportMode) configureExportMode()
        }
    }

    /** 导出模式：复用复制页的排版，换标题/按钮文案并打开「是否继承」开关。 */
    private fun configureExportMode() {
        binding.headTitle.text = "导出角色"
        binding.btnSave.text = "导出"
        binding.inheritNameSwitch.visibility = View.VISIBLE
        binding.inheritRelationSwitch.visibility = View.VISIBLE
        binding.copyMemoryLabel.text = "带聊天记忆"
        binding.copyMemorySwitch.isChecked = false
        binding.inheritNameSwitch.isChecked = true
        binding.inheritRelationSwitch.isChecked = true
        binding.nameInput.isEnabled = true
        setRelationControlsEnabled(true)
    }

    /** 关闭/开启关系控件（滑杆 + 关系类型芯片）。 */
    private fun setRelationControlsEnabled(enabled: Boolean) {
        binding.affinitySlider.isEnabled = enabled
        binding.kindGroup.alpha = if (enabled) 1f else 0.4f
        for (i in 0 until binding.kindGroup.childCount) {
            binding.kindGroup.getChildAt(i).isEnabled = enabled
        }
    }

    /** 导入模式：读文件、解析、对齐自定义性格（此时不写全局目录），预填复制页。 */
    private suspend fun loadImport() {
        val parsed = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(importUriString)
                val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("无法读取文件")
                if (text.length > MAX_IMPORT_CHARS) error("角色文件过大")
                val file = CharacterTransfer.parse(text)
                val base = if (file.options.includeRelation) {
                    file.character.personality
                } else {
                    CharacterTransfer.resetRelation(file.character.personality)
                }
                val catalog = CustomTraitsStore.load(this@CompanionDuplicateActivity)
                val rec = CharacterTransfer.reconcileTraits(base, file.customTraits, catalog)
                Triple(file, rec, RelationCodec.read(rec.personality.toString()))
            }
        }
        val (file, rec, prof) = parsed.getOrElse { e ->
            Toast.makeText(
                this@CompanionDuplicateActivity,
                e.message ?: "导入文件解析失败",
                Toast.LENGTH_LONG,
            ).show()
            finish()
            return
        }
        importFile = file
        importPersonality = rec.personality
        importCatalog = rec.catalog
        importCreatedTraits = rec.created
        source = null
        profile = prof

        binding.headTitle.text = "导入角色"
        binding.btnSave.text = "导入"
        binding.copyMemoryLabel.text = "导入聊天记忆"
        binding.copyMemorySwitch.isChecked = file.memory != null
        binding.copyMemorySwitch.isEnabled = file.memory != null
        val name = if (file.options.includeName && file.character.name.isNotBlank()) {
            file.character.name
        } else {
            CharacterTransfer.DEFAULT_NAME
        }
        binding.nameInput.setText(name)
        binding.nameInput.setSelection(binding.nameInput.text?.length ?: 0)
        binding.affinitySlider.value = prof.affinity.toFloat().coerceIn(-100f, 100f)
        binding.affinityBig.text = prof.affinity.toString()
        renderKinds()
    }

    /** 关系类型芯片：默认选中原角色的类型，点一下就换（不在这里落库，保存时统一写）。 */
    private fun renderKinds() {
        val group: ChipGroup = binding.kindGroup
        group.removeAllViews()
        RelationKind.entries.forEach { kind ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, group, false) as Chip
            chip.id = View.generateViewId()
            // 自定义关系沿用原角色填的字（复制页是「继承」导向，不在此重新输入）
            chip.text = if (kind == RelationKind.CUSTOM) {
                profile.customLabel.ifBlank { kind.label }
            } else {
                kind.label
            }
            chip.isChecked = kind == profile.kind
            chip.setOnClickListener {
                for (i in 0 until group.childCount) {
                    (group.getChildAt(i) as? Chip)?.isChecked = group.getChildAt(i) === chip
                }
                // 切到预设类型时清掉自定义文字，避免留着脏字段
                profile = profile.copy(
                    kind = kind,
                    customLabel = if (kind == RelationKind.CUSTOM) profile.customLabel else "",
                )
            }
            group.addView(chip)
        }
    }

    /** 保存数据到持久层：复制模式走 CompanionDuplicator，导入模式写角色 + 可选记忆 + 新建性格。 */
    private fun save() {
        if (saving) return
        if (exportMode) {
            saveExport()
            return
        }
        if (importUriString != null) {
            saveImport()
            return
        }
        val source = source ?: return
        var name = binding.nameInput.text?.toString()?.trim().orEmpty()
        if (name.isBlank()) {
            binding.nameInput.error = "给新角色起个名字"
            return
        }
        saving = true
        binding.btnSave.isEnabled = false

        lifecycleScope.launch {
            val affinity = binding.affinitySlider.value.toInt()
            // 名字可能在填写期间被别的会话占掉，保存时再查一次
            if (withContext(Dispatchers.IO) { db.companionDao().findByName(name).isNotEmpty() }) {
                name = source.name
            }
            val options = CompanionDuplicator.DuplicateOptions(
                name = name,
                kind = profile.kind,
                affinity = affinity,
                copyMemory = binding.copyMemorySwitch.isChecked,
            )
            val created = withContext(Dispatchers.IO) {
                val fresh = CompanionDuplicator.buildCopy(source, options)
                val id = db.companionDao().upsert(fresh)
                val saved = fresh.copy(id = id)
                if (options.copyMemory) {
                    CompanionDuplicator.copyMemoryTo(db, source.id, saved)
                }
                saved
            }
            val tier = AffinityTier.of(affinity).label
            Toast.makeText(
                this@CompanionDuplicateActivity,
                "已复制「${created.name}」：${profile.displayKindLabel} · $tier" +
                    if (binding.copyMemorySwitch.isChecked) "，记忆已带走" else "，从头认识",
                Toast.LENGTH_LONG,
            ).show()
            finish()
        }
    }

    /** 导出保存：按页面里的名字 / 关系 / 好感度 / 记忆开关生成 JSON，再交给系统文件选择器。 */
    private fun saveExport() {
        val src = source ?: return
        val includeName = binding.inheritNameSwitch.isChecked
        val includeRelation = binding.inheritRelationSwitch.isChecked
        val includeMemory = binding.copyMemorySwitch.isChecked
        val typedName = binding.nameInput.text?.toString()?.trim().orEmpty()
        if (includeName && typedName.isBlank()) {
            binding.nameInput.error = "给角色起个名字"
            return
        }
        saving = true
        binding.btnSave.isEnabled = false
        lifecycleScope.launch {
            val affinity = binding.affinitySlider.value.toInt()
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val personalityJson = if (includeRelation) {
                        RelationCodec.write(src.personalityJson, profile.copy(affinity = affinity))
                    } else {
                        src.personalityJson
                    }
                    val target = src.copy(
                        name = if (includeName) typedName else src.name,
                        personalityJson = personalityJson,
                    )
                    val options = CharacterTransfer.ExportOptions(
                        includeMemory = includeMemory,
                        includeRelation = includeRelation,
                        includeName = includeName,
                    )
                    val file = CharacterTransfer.buildExport(
                        db = db,
                        companion = target,
                        catalog = CustomTraitsStore.load(this@CompanionDuplicateActivity),
                        options = options,
                    )
                    val safeBase = (if (includeName) typedName else src.name).ifBlank { "character" }
                        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    CharacterTransfer.encode(file) to "$safeBase.character.json"
                }
            }
            result.onSuccess { (json, fileName) ->
                pendingExportJson = json
                exportSaver.launch(fileName)
            }.onFailure { e ->
                saving = false
                binding.btnSave.isEnabled = true
                Toast.makeText(
                    this@CompanionDuplicateActivity,
                    "导出失败：${e.message ?: "未知错误"}",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    /** 写入导出 JSON；成功即关闭页面。 */
    private fun writeExport(uri: Uri?) {
        val json = pendingExportJson
        pendingExportJson = null
        if (uri == null) {
            saving = false
            binding.btnSave.isEnabled = true
            return
        }
        if (json == null) return
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                val stream = runCatching { contentResolver.openOutputStream(uri) }.getOrNull()
                if (stream == null) {
                    false
                } else {
                    runCatching { stream.use { it.write(json.toByteArray(Charsets.UTF_8)) } }.isSuccess
                }
            }
            if (ok) {
                Toast.makeText(this@CompanionDuplicateActivity, "角色已导出", Toast.LENGTH_SHORT).show()
                finish()
            } else {
                saving = false
                binding.btnSave.isEnabled = true
                Toast.makeText(
                    this@CompanionDuplicateActivity,
                    "写入失败，换个位置再试一次",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    /** 导入保存：按页面里最终的名字 / 关系 / 好感度 / 记忆开关落库（重名自动加序号）。 */
    private fun saveImport() {
        val file = importFile ?: return
        val basePersonality = importPersonality ?: return
        val catalog = importCatalog ?: return
        val name = binding.nameInput.text?.toString()?.trim().orEmpty()
        if (name.isBlank()) {
            binding.nameInput.error = "给角色起个名字"
            return
        }
        saving = true
        binding.btnSave.isEnabled = false
        val copyMemory = binding.copyMemorySwitch.isChecked && file.memory != null
        lifecycleScope.launch {
            val affinity = binding.affinitySlider.value.toInt()
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val finalName = CharacterTransfer.uniqueName(db, name)
                    val finalProfile = profile.copy(affinity = affinity)
                    val personalityJson = RelationCodec.write(basePersonality.toString(), finalProfile)
                    CharacterTransfer.importIntoDb(
                        db = db,
                        context = applicationContext,
                        file = file,
                        name = finalName,
                        personalityJson = personalityJson,
                        catalog = catalog,
                        copyMemory = copyMemory,
                        stage = CharacterTransfer.stageFor(affinity),
                    )
                    finalName
                }
            }
            result.onSuccess { finalName ->
                val traits = if (importCreatedTraits.isEmpty()) "" else "，新建性格：${importCreatedTraits.joinToString("、")}"
                val memory = if (copyMemory) "，已带上记忆" else "，仅性格"
                Toast.makeText(
                    this@CompanionDuplicateActivity,
                    "已导入「$finalName」$memory$traits",
                    Toast.LENGTH_LONG,
                ).show()
                finish()
            }.onFailure { e ->
                saving = false
                binding.btnSave.isEnabled = true
                Toast.makeText(
                    this@CompanionDuplicateActivity,
                    "导入失败：${e.message ?: "未知错误"}",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    companion object {
        private const val EXTRA_COMPANION_ID = "companionId"
        private const val EXTRA_IMPORT_URI = "importUri"
        private const val EXTRA_EXPORT_MODE = "exportMode"

        /** 导入文件大小上限（字符），防止误选超大文件把内存撑爆。 */
        private const val MAX_IMPORT_CHARS = 64 * 1024 * 1024

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param companionId 角色标识
         * @return Intent 类型结果
         */
        fun intent(context: Context, companionId: Long): Intent =
            Intent(context, CompanionDuplicateActivity::class.java)
                .putExtra(EXTRA_COMPANION_ID, companionId)

        /**
         * 导出角色入口：复用本页选名字 / 关系 / 好感度 / 是否带记忆 / 是否继承。
         * @param context 上下文
         * @param companionId 要导出的角色
         */
        fun intentExport(context: Context, companionId: Long): Intent =
            Intent(context, CompanionDuplicateActivity::class.java)
                .putExtra(EXTRA_COMPANION_ID, companionId)
                .putExtra(EXTRA_EXPORT_MODE, true)

        /**
         * 导入角色入口：复用本页选名字 / 关系 / 好感度 / 是否带记忆。
         * @param context 上下文
         * @param uri 角色 JSON 文件（SAF content://）
         */
        fun intentImport(context: Context, uri: Uri): Intent =
            Intent(context, CompanionDuplicateActivity::class.java)
                .putExtra(EXTRA_IMPORT_URI, uri.toString())
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
