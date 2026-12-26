package com.rabbitc.aicompanion.core.companion

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 角色定位与角色级能力开关的编解码（存 `CompanionEntity.personalityJson`）。
 *
 * 与全局偏好分开：老角色没有这些键时一律回落到「陪伴角色 + 情绪开 + 关系开 +
 * 陪伴模式开 + 关系锁定关」，因此不需要 Room 迁移，也不会改变已有角色的任何行为。
 *
 * 边界：
 * - `personaKind` 只决定稳定区模板与输出契约；性格仍由 styles / sliders / MBTI / longDoc 负责；
 * - `moodEnabled` / `relationEnabled` / `companionMode` / `relationLocked` 是**角色级权限开关**，
 *   只认 JSON 布尔字面量，字符串 `"true"` 或数字 1 一律按默认值处理，避免脏数据误改行为；
 * - `companionMode` 与 `relationLocked` **仅对陪伴类型有效**，军师角色一律不生效（见 `*AppliesOf`）；
 * - 所有方法纯 JVM 可测，不依赖 Android Context 或 Room。
 */
object PersonaSettings {

    // ---- 键名与默认值：与 CLI 的 persona.rs 共用同一套 camelCase schema ----

    const val KEY_PERSONA_KIND = "personaKind"
    const val KEY_MOOD_ENABLED = "moodEnabled"
    const val KEY_RELATION_ENABLED = "relationEnabled"
    const val KEY_ADVISOR_SCENE = "advisorScene"
    const val KEY_ADVISOR_TONE = "advisorTone"
    const val KEY_ADVISOR_PROFILE = "advisorProfile"
    /** 陪伴模式：默认开，开启后无论隔多久不联系都不责怪用户；仅陪伴类型生效。 */
    const val KEY_COMPANION_MODE = "companionMode"
    /** 不让 Ta 修改关系：角色级锁定，取代旧聊天全局设置；仅陪伴类型生效。 */
    const val KEY_RELATION_LOCKED = "relationLocked"

    const val KIND_COMPANION = "COMPANION"
    const val KIND_ADVISOR = "ADVISOR"

    const val DEFAULT_PERSONA_KIND = KIND_COMPANION
    const val DEFAULT_MOOD_ENABLED = true
    const val DEFAULT_RELATION_ENABLED = true
    const val DEFAULT_COMPANION_MODE = true
    const val DEFAULT_RELATION_LOCKED = false

    private val json = Json { ignoreUnknownKeys = true }

    /** 解析人格 JSON 为对象；坏 JSON 或非对象返回 null，由各读取器回落默认值。 */
    private fun objOf(raw: String): JsonObject? =
        runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()

    /** 只认 JSON 布尔字面量：JsonElement.toString() 对字符串会带引号，能挡住 `"true"` / 1。 */
    private fun boolOf(raw: String, key: String, default: Boolean): Boolean {
        val obj = objOf(raw) ?: return default
        return when (obj[key]?.toString()) {
            "true" -> true
            "false" -> false
            else -> default
        }
    }

    /** 读取字符串字段并 trim；空串或坏 JSON 返回空串。 */
    private fun stringOf(raw: String, key: String): String =
        objOf(raw)?.get(key)?.jsonPrimitive?.content?.trim().orEmpty()

    // ---- 角色定位：未知值回落陪伴角色 ----

    /**
     * 角色定位；只接受 `COMPANION` / `ADVISOR`，其余一律按 [KIND_COMPANION] 处理。
     *
     * 用字符串而不是枚举反序列化，是为了遇到旧数据或手改 JSON 时不会整份人格解析失败。
     *
     * @param personalityJson 角色人格 JSON
     * @return 规范化的角色定位键
     */
    fun kindOf(personalityJson: String): String = when (stringOf(personalityJson, KEY_PERSONA_KIND)) {
        KIND_ADVISOR -> KIND_ADVISOR
        else -> KIND_COMPANION
    }

    /**
     * 是否为军师顾问角色；决定稳定区模板与输出契约。
     * @param personalityJson 角色人格 JSON
     */
    fun isAdvisor(personalityJson: String): Boolean = kindOf(personalityJson) == KIND_ADVISOR

    /**
     * 读取**已明确选定**的角色定位；空串 / 缺键 / 未知值一律返回 null，表示尚未选择。
     *
     * 角色类型只允许在新建 / 首次设置时选一次，选定后不可二次修改；
     * 必须把这个「已选」状态和 [kindOf] 的「行为回落」分开，否则老角色一被自动保存
     * 就会被写成 `COMPANION` 而永久锁死，再也没机会切成军师。
     *
     * @param personalityJson 角色人格 JSON
     * @return `COMPANION` / `ADVISOR`，或 null（尚未选择）
     */
    fun selectedKindOf(personalityJson: String): String? =
        when (stringOf(personalityJson, KEY_PERSONA_KIND)) {
            KIND_COMPANION -> KIND_COMPANION
            KIND_ADVISOR -> KIND_ADVISOR
            else -> null
        }

    // ---- 角色级能力开关：缺省开启，与旧全局行为一致 ----

    /**
     * 本角色是否启用情绪系统；关闭后不写 `mood_events`、不注入情绪 prompt、不演化情绪。
     * @param personalityJson 角色人格 JSON
     */
    fun moodEnabledOf(personalityJson: String): Boolean =
        boolOf(personalityJson, KEY_MOOD_ENABLED, DEFAULT_MOOD_ENABLED)

    /**
     * 本角色是否启用关系系统；关闭后不注入关系档案 / relation 指令、不演化关系类型。
     * @param personalityJson 角色人格 JSON
     */
    fun relationEnabledOf(personalityJson: String): Boolean =
        boolOf(personalityJson, KEY_RELATION_ENABLED, DEFAULT_RELATION_ENABLED)

    // ---- 军师专属参数：仅 ADVISOR 生效，进动态区或一次性背景 ----

    /** 军师场景（回老板 / 回情侣 / 回 HR / 自定义文本）。 */
    fun advisorSceneOf(personalityJson: String): String =
        stringOf(personalityJson, KEY_ADVISOR_SCENE)

    /** 军师语气（稳妥 / 高情商 / 直率 / 有边界感）。 */
    fun advisorToneOf(personalityJson: String): String =
        stringOf(personalityJson, KEY_ADVISOR_TONE)

    /**
     * 军师常驻背景资料（简历要点 / 求职状态 / 对方偏好等）。
     *
     * 只进动态区，绝不进稳定 system，避免用户改资料时打穿前缀缓存。
     */
    fun advisorProfileOf(personalityJson: String): String =
        stringOf(personalityJson, KEY_ADVISOR_PROFILE)

    // ---- 陪伴模式与关系锁定：存储读取 + 仅陪伴类型生效门控 ----

    /**
     * 读取陪伴模式的存储值（默认开，严格只认 JSON 布尔字面量）。
     *
     * 这是纯存储读取；实际是否生效请用 [companionModeAppliesOf]。
     */
    fun companionModeOf(personalityJson: String): Boolean =
        boolOf(personalityJson, KEY_COMPANION_MODE, DEFAULT_COMPANION_MODE)

    /**
     * 陪伴模式是否真正生效：只有陪伴类型 + 开关打开才为真。
     *
     * 军师只给沟通策略建议，不演「久别重逢」的情绪戏，也不参与关系演化，
     * 因此陪伴模式规则与「隐藏经过时长」对军师一律不生效。
     */
    fun companionModeAppliesOf(personalityJson: String): Boolean =
        !isAdvisor(personalityJson) && companionModeOf(personalityJson)

    /**
     * 读取「不让 Ta 修改关系」的存储值（默认关，严格只认 JSON 布尔字面量）。
     *
     * 这是纯存储读取；实际是否生效请用 [relationLockAppliesOf]。
     */
    fun relationLockedOf(personalityJson: String): Boolean =
        boolOf(personalityJson, KEY_RELATION_LOCKED, DEFAULT_RELATION_LOCKED)

    /**
     * 关系锁定是否真正生效：只有陪伴类型 + 开关打开才为真。
     *
     * 与角色级 `relationEnabled` 配合：军师的关系系统本就关闭，
     * 这里再显式限定类型，保证锁定语义绝不会串到军师角色上。
     */
    fun relationLockAppliesOf(personalityJson: String): Boolean =
        !isAdvisor(personalityJson) && relationLockedOf(personalityJson)
}
