package com.rabbitc.aicompanion.core.export

import android.content.Context
import com.rabbitc.aicompanion.core.companion.CompanionDuplicator
import com.rabbitc.aicompanion.core.companion.CustomConflict
import com.rabbitc.aicompanion.core.companion.CustomTrait
import com.rabbitc.aicompanion.core.companion.CustomTraitCatalog
import com.rabbitc.aicompanion.core.companion.CustomTraitCategory
import com.rabbitc.aicompanion.core.companion.CustomTraitsStore
import com.rabbitc.aicompanion.core.companion.SystemTraits
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.data.db.RelationPointEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.util.UUID

/**
 * 角色导入 / 导出（统一 JSON 文件，与 CLI `cli/src/transfer.rs` 同一格式，两端可互导）。
 *
 * 文件内容：角色档案（人格 + AI 覆盖参数）+ 选中性格标签的完整定义 + 可选记忆
 * （摘要 / 消息 / 好感变化 / 情绪事件）。导出选项写进 `options`：
 * - `includeMemory` 是否带记忆；
 * - `includeRelation` 是否继承原来的关系类型 / 好感度 / 稳定度（关掉则重置为陌生人 30）；
 * - `includeName` 是否继承角色名字（关掉时文件不带名字，导入用默认名）。
 *
 * 自定义性格规则与 CLI 一致：导入时把文件里每个选中标签的定义和系统内置 / 本机目录比对
 * （类别、描述、示例、矛盾都要一致）。本机没有定义的自动创建；同名但定义不符的自动创建
 * `咸鱼2`、`咸鱼3`… 并把角色里选中的标签改成新名字后导入。
 */
object CharacterTransfer {

    const val FORMAT = "aicompanion.character"
    const val VERSION = 1
    const val DEFAULT_NAME = "糖糖"
    const val TRAIT_LABEL_MAX = 12

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        explicitNulls = false
    }

    @Serializable
    data class ExportOptions(
        val includeMemory: Boolean = false,
        val includeRelation: Boolean = true,
        val includeName: Boolean = true,
    )

    @Serializable
    data class ExportedCharacter(
        val name: String = "",
        val personality: JsonObject = JsonObject(emptyMap()),
        val aiOverrideEnabled: Boolean = false,
        val aiTemperature: Double = -1.0,
        val aiThinkingMode: Int = -1,
        val aiFileParsingOverride: Int = -1,
        val relationshipStage: String = "",
    )

    @Serializable
    data class ExportedConflict(val other: String = "", val reason: String = "")

    @Serializable
    data class ExportedTrait(
        val category: String = "",
        val label: String = "",
        val explanation: String = "",
        val examples: String = "",
        val conflicts: List<ExportedConflict> = emptyList(),
    )

    @Serializable
    data class ExportedMessage(val role: String = "", val content: String = "", val at: Long = 0)

    @Serializable
    data class ExportedRelationPoint(
        val at: Long = 0,
        val value: Int = 0,
        val delta: Int = 0,
        val note: String = "",
    )

    @Serializable
    data class ExportedMoodEvent(
        val at: Long = 0,
        val v: Double = 0.0,
        val a: Double = 0.0,
        val tension: Double = 0.0,
        val why: String = "",
        val cause: String = "",
        val kind: String = "appraisal",
        val durationMin: Int = 0,
        val sootheCount: Int = 0,
    )

    @Serializable
    data class ExportedMemory(
        val summary: String = "",
        val summaryCursor: Int = 0,
        val messages: List<ExportedMessage> = emptyList(),
        val relationPoints: List<ExportedRelationPoint> = emptyList(),
        val moodEvents: List<ExportedMoodEvent> = emptyList(),
    )

    @Serializable
    data class CharacterExportFile(
        val format: String = FORMAT,
        val version: Int = VERSION,
        val exportedAt: Long = 0,
        val options: ExportOptions = ExportOptions(),
        val character: ExportedCharacter = ExportedCharacter(),
        val customTraits: List<ExportedTrait> = emptyList(),
        val memory: ExportedMemory? = null,
    )

    /** 标签冲突处理结果：更新后的全局目录 + 改名后的性格 + 新建的标签名。 */
    data class ReconcileResult(
        val catalog: CustomTraitCatalog,
        val personality: JsonObject,
        val created: List<String>,
    )

    // ---------- 序列化 ----------

    fun encode(file: CharacterExportFile): String =
        json.encodeToString(CharacterExportFile.serializer(), file)

    /**
     * 解析并校验导入文件。
     * @throws IllegalArgumentException 格式不对 / 不是陪伴Ta角色文件 / 版本过新
     */
    fun parse(text: String): CharacterExportFile {
        val file = try {
            json.decodeFromString(CharacterExportFile.serializer(), text)
        } catch (e: Exception) {
            throw IllegalArgumentException("不是有效的角色 JSON 文件：${e.message}")
        }
        if (file.format != FORMAT) throw IllegalArgumentException("不是陪伴Ta角色文件（format=${file.format}）")
        if (file.version !in 1..VERSION) throw IllegalArgumentException("不支持的角色文件版本：${file.version}")
        return file
    }

    /** 解析 personalityJson 字符串为 JSON 对象；坏数据按空对象处理。 */
    fun parsePersonality(raw: String): JsonObject =
        runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrDefault(JsonObject(emptyMap()))

    // ---------- 导出 ----------

    /**
     * 生成角色导出文件（读取角色、自定义标签目录、可选记忆）。
     * @param db 数据库
     * @param companion 要导出的角色
     * @param catalog 当前自定义标签目录
     * @param options 导出选项
     */
    suspend fun buildExport(
        db: AppDatabase,
        companion: CompanionEntity,
        catalog: CustomTraitCatalog,
        options: ExportOptions,
        now: Long = System.currentTimeMillis(),
    ): CharacterExportFile {
        val parsed = parsePersonality(companion.personalityJson)
        val personality = if (options.includeRelation) parsed else resetRelation(parsed)
        val memory = if (options.includeMemory) {
            val conv = db.conversationDao().getLatest(companion.id)
            val messages = conv?.let { db.messageDao().getByConversation(it.id) }.orEmpty()
                .filter { it.role == "user" || it.role == "assistant" }
                .map { ExportedMessage(it.role, it.content, it.createdAt) }
            val points = db.relationPointDao().getByCompanion(companion.id)
                .map { ExportedRelationPoint(it.at, it.value, it.delta, it.note) }
            val events = db.moodEventDao().getByCompanion(companion.id)
                .map {
                    ExportedMoodEvent(
                        at = it.at, v = it.v, a = it.a, tension = it.tension, why = it.why,
                        cause = it.cause, kind = it.kind, durationMin = it.durationMin,
                        sootheCount = it.sootheCount,
                    )
                }
            ExportedMemory(
                summary = conv?.summary.orEmpty(),
                summaryCursor = conv?.summaryCursor ?: 0,
                messages = messages,
                relationPoints = points,
                moodEvents = events,
            )
        } else {
            null
        }
        return CharacterExportFile(
            format = FORMAT,
            version = VERSION,
            exportedAt = now,
            options = options,
            character = ExportedCharacter(
                name = if (options.includeName) companion.name else "",
                personality = personality,
                aiOverrideEnabled = companion.aiOverrideEnabled,
                aiTemperature = companion.aiTemperature,
                aiThinkingMode = companion.aiThinkingMode,
                aiFileParsingOverride = companion.aiFileParsingOverride,
                relationshipStage = companion.relationshipStage,
            ),
            customTraits = collectTraits(personality, catalog),
            memory = memory,
        )
    }

    /** 不继承关系时把 personality 里的关系字段重置为默认（陌生人 / 好感 30 / 无稳定度）。 */
    fun resetRelation(personality: JsonObject): JsonObject {
        val merged = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>(personality)
        merged["relationKind"] = JsonPrimitive("STRANGER")
        merged["affinity"] = JsonPrimitive(30)
        merged.remove("relationStability")
        merged.remove("cooldown") // 老字段兼容兜底，正常不存在
        merged.remove("relationCooldownTarget")
        merged.remove("relationCooldownTurns")
        merged.remove("relationLabel")
        return JsonObject(merged)
    }

    /** 角色选中的标签（数组 + 滑块名），同时推断类别；顺序与 CLI 端一致。 */
    fun selectedLabels(personality: JsonObject): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val seen = HashSet<String>()
        for ((key, cat) in listOf(
            "styles" to "style", "dynamics" to "dynamics",
            "emotions" to "emotion", "expressions" to "expression",
        )) {
            val arr = personality[key] as? JsonArray ?: continue
            for (el in arr) {
                val p = el as? JsonPrimitive ?: continue
                if (!p.isString) continue
                val label = p.content.trim()
                if (label.isNotEmpty() && seen.add(label)) out += label to cat
            }
        }
        (personality["sliders"] as? JsonObject)?.keys?.forEach { k ->
            val label = k.trim()
            if (label.isNotEmpty() && seen.add(label)) out += label to "slider"
        }
        return out
    }

    /** 收集角色选中标签的完整定义（内置 + 本机自定义 + 无定义的占位）。 */
    fun collectTraits(personality: JsonObject, catalog: CustomTraitCatalog): List<ExportedTrait> {
        val out = mutableListOf<ExportedTrait>()
        for ((label, inferred) in selectedLabels(personality)) {
            val builtin = SystemTraits.builtinConfigOf(label)
            if (builtin != null) {
                out += ExportedTrait(
                    category = builtin.category.key, label = label,
                    explanation = builtin.explanation, examples = builtin.examples,
                    conflicts = builtin.conflicts.map { ExportedConflict(it.other, it.reason) },
                )
                continue
            }
            val custom = catalog.traits.firstOrNull { it.label == label }
            if (custom != null) {
                out += ExportedTrait(
                    category = custom.category.key, label = label,
                    explanation = custom.explanation, examples = custom.examples,
                    conflicts = custom.conflicts.map { ExportedConflict(it.other, it.reason) },
                )
                continue
            }
            out += ExportedTrait(category = inferred, label = label)
        }
        return out
    }

    // ---------- 自定义性格冲突处理 ----------

    /**
     * 导入前对齐性格标签目录：
     * - 本机没有定义 → 自动创建（定义来自文件）；
     * - 同名但类别 / 描述 / 示例 / 矛盾不完全一致 → 创建 `label2`、`label3`… 并改写性格里的选择；
     * - 完全一致 → 复用本机定义。
     *
     * @param personality 文件里的性格对象
     * @param imported 文件里的标签定义
     * @param catalog 本机现有自定义标签目录
     */
    fun reconcileTraits(
        personality: JsonObject,
        imported: List<ExportedTrait>,
        catalog: CustomTraitCatalog,
    ): ReconcileResult {
        val used = HashSet<String>()
        used += SystemTraits.ALL_LABELS
        catalog.traits.forEach { used += it.label }
        val createdTraits = mutableListOf<CustomTrait>()
        val createdLabels = mutableListOf<String>()
        val mapping = HashMap<String, String>()

        for ((label, inferred) in selectedLabels(personality)) {
            val exp = imported.firstOrNull { it.label.trim() == label }
            val builtin = SystemTraits.builtinConfigOf(label)
            if (builtin != null) {
                if (exp != null && !matchesBuiltin(exp, builtin)) {
                    val newLabel = uniqueTraitLabel(label, used)
                    used += newLabel
                    mapping[label] = newLabel
                    createdLabels += newLabel
                    createdTraits += defFromExport(exp, newLabel, inferred)
                }
                continue
            }
            val local = catalog.traits.firstOrNull { it.label == label }
            if (local != null) {
                if (exp != null && !matchesCustom(exp, local)) {
                    val newLabel = uniqueTraitLabel(label, used)
                    used += newLabel
                    mapping[label] = newLabel
                    createdLabels += newLabel
                    createdTraits += defFromExport(exp, newLabel, inferred)
                }
                continue
            }
            val def = exp?.let { defFromExport(it, label, inferred) }
                ?: CustomTrait(id = newId(), category = categoryOf(inferred), label = label)
            used += label
            createdLabels += label
            createdTraits += def
        }

        // 新建标签的矛盾指向被改名标签时一起改
        val remapped = createdTraits.map { t ->
            if (mapping.isEmpty()) t else t.copy(
                conflicts = t.conflicts.map { c -> c.copy(other = mapping[c.other] ?: c.other) },
            )
        }
        return ReconcileResult(
            catalog = CustomTraitCatalog(catalog.traits + remapped),
            personality = rewritePersonality(personality, mapping),
            created = createdLabels,
        )
    }

    private fun newId(): String = UUID.randomUUID().toString()

    private fun categoryOf(key: String): CustomTraitCategory =
        CustomTraitCategory.entries.firstOrNull { it.key == key.trim().lowercase() } ?: CustomTraitCategory.STYLE

    private fun defFromExport(exp: ExportedTrait, label: String, inferred: String): CustomTrait {
        val cat = if (exp.category.isBlank()) inferred else exp.category.trim().lowercase()
        return CustomTrait(
            id = newId(),
            category = categoryOf(cat),
            label = label,
            explanation = exp.explanation.trim(),
            examples = exp.examples.trim(),
            conflicts = exp.conflicts
                .filter { it.other.trim().isNotEmpty() }
                .map { CustomConflict(it.other.trim(), it.reason.trim()) },
        )
    }

    private fun matchesBuiltin(exp: ExportedTrait, builtin: CustomTrait): Boolean =
        exp.category.trim().lowercase() == builtin.category.key &&
            exp.explanation.trim() == builtin.explanation.trim() &&
            exp.examples.trim() == builtin.examples.trim() &&
            normExported(exp.conflicts) == normCustom(builtin.conflicts)

    private fun matchesCustom(exp: ExportedTrait, custom: CustomTrait): Boolean =
        exp.category.trim().lowercase() == custom.category.key &&
            exp.explanation.trim() == custom.explanation.trim() &&
            exp.examples.trim() == custom.examples.trim() &&
            normExported(exp.conflicts) == normCustom(custom.conflicts)

    private fun normExported(list: List<ExportedConflict>): List<Pair<String, String>> =
        normConflictPairs(list.map { it.other.trim() to it.reason.trim() })

    private fun normCustom(list: List<CustomConflict>): List<Pair<String, String>> =
        normConflictPairs(list.map { it.other.trim() to it.reason.trim() })

    private fun normConflictPairs(list: List<Pair<String, String>>): List<Pair<String, String>> =
        list.sortedWith(compareBy({ it.first }, { it.second })).distinct()

    private fun uniqueTraitLabel(base: String, used: Set<String>): String {
        var n = 2
        while (true) {
            val suffix = n.toString()
            val maxBase = (TRAIT_LABEL_MAX - suffix.length).coerceAtLeast(1)
            val candidate = base.take(maxBase) + suffix
            if (candidate !in used) return candidate
            n++
        }
    }

    private fun rewritePersonality(personality: JsonObject, mapping: Map<String, String>): JsonObject {
        if (mapping.isEmpty()) return personality
        val out = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>(personality)
        for (key in listOf("styles", "dynamics", "emotions", "expressions")) {
            val arr = out[key] as? JsonArray ?: continue
            out[key] = JsonArray(arr.map { el ->
                val p = el as? JsonPrimitive
                if (p != null && p.isString) JsonPrimitive(mapping[p.content] ?: p.content) else el
            })
        }
        val sliders = out["sliders"] as? JsonObject
        if (sliders != null) {
            val rebuilt = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
            sliders.forEach { (k, v) -> rebuilt[mapping[k] ?: k] = v }
            out["sliders"] = JsonObject(rebuilt)
        }
        return JsonObject(out)
    }

    // ---------- 导入 ----------

    /** 生成不重名的角色名：重名时追加 2、3… */
    suspend fun uniqueName(db: AppDatabase, desired: String): String {
        val base = desired.trim().ifBlank { DEFAULT_NAME }
        var n = 1
        while (true) {
            val candidate = if (n == 1) base else "$base$n"
            if (db.companionDao().findByName(candidate).isEmpty()) return candidate
            n++
        }
    }

    /**
     * 落库导入：写入角色（可选整包记忆）、保存新建的自定义性格目录。
     * @param personalityJson 已完成关系编辑后的 personality JSON
     * @param catalog 冲突处理后的全局目录
     * @param copyMemory 是否导入文件里的记忆（文件没记忆时忽略）
     * @param stage 关系阶段（按最终好感度档位算好传进来）
     */
    suspend fun importIntoDb(
        db: AppDatabase,
        context: Context,
        file: CharacterExportFile,
        name: String,
        personalityJson: String,
        catalog: CustomTraitCatalog,
        copyMemory: Boolean,
        stage: String,
        now: Long = System.currentTimeMillis(),
    ): CompanionEntity {
        val entity = CompanionEntity(
            name = name,
            personalityJson = personalityJson,
            relationshipStage = stage,
            aiOverrideEnabled = file.character.aiOverrideEnabled,
            aiTemperature = file.character.aiTemperature.coerceIn(-1.0, 1.2),
            aiThinkingMode = file.character.aiThinkingMode,
            aiFileParsingOverride = file.character.aiFileParsingOverride,
            createdAt = now,
            updatedAt = now,
        )
        val id = db.companionDao().upsert(entity)
        val saved = entity.copy(id = id)

        val mem = if (copyMemory) file.memory else null
        if (mem != null) {
            val conv = ConversationEntity(
                companionId = id,
                title = "与${name}的对话",
                summary = mem.summary,
                summaryCursor = mem.summaryCursor,
                createdAt = now,
                updatedAt = now,
            )
            val convId = db.conversationDao().upsert(conv)
            mem.messages.forEach { m ->
                if ((m.role == "user" || m.role == "assistant") && m.content.isNotBlank()) {
                    db.messageDao().upsert(
                        MessageEntity(
                            conversationId = convId,
                            role = m.role,
                            content = m.content,
                            createdAt = if (m.at > 0) m.at else now,
                            analyzed = true,
                        ),
                    )
                }
            }
            mem.relationPoints.forEach { p ->
                db.relationPointDao().insert(
                    RelationPointEntity(
                        companionId = id, at = p.at, value = p.value, delta = p.delta, note = p.note,
                    ),
                )
            }
            mem.moodEvents.forEach { e ->
                db.moodEventDao().insert(
                    MoodEventEntity(
                        companionId = id, at = e.at, v = e.v, a = e.a, tension = e.tension,
                        why = e.why, cause = e.cause,
                        kind = e.kind.ifBlank { "appraisal" },
                        durationMin = e.durationMin, sootheCount = e.sootheCount,
                    ),
                )
            }
        }
        // 只有确认导入后才把新建的自定义性格写进全局目录
        if (catalog.traits.isNotEmpty()) CustomTraitsStore.save(context, catalog)
        return saved
    }

    /** 阶段文案：和复制角色共用同一套档位映射。 */
    fun stageFor(affinity: Int): String = CompanionDuplicator.stageFor(affinity)

    /** 供测试与校验：按标签名生成唯一序号标签（暴露给单测）。 */
    fun makeUniqueTraitLabel(base: String, existing: Set<String>): String = uniqueTraitLabel(base, existing)

    /** 供测试与校验：比较导出定义与本机目录的规则是否冲突（暴露给单测）。 */
    fun definitionsMatch(a: ExportedTrait, b: ExportedTrait): Boolean =
        a.category.trim().lowercase() == b.category.trim().lowercase() &&
            a.explanation.trim() == b.explanation.trim() &&
            a.examples.trim() == b.examples.trim() &&
            a.conflicts.map { it.other.trim() to it.reason.trim() }.sortedWith(compareBy({ it.first }, { it.second })).distinct() ==
            b.conflicts.map { it.other.trim() to it.reason.trim() }.sortedWith(compareBy({ it.first }, { it.second })).distinct()
}
