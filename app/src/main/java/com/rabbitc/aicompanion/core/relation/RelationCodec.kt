package com.rabbitc.aicompanion.core.relation

import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates
import com.rabbitc.aicompanion.ui.avatar.Gender

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * 关系档案在 `personalityJson` 里的读写。
 *
 * 读写都用「读 -> 改 -> 写回一个 JSON 对象」的方式，**不重写整个 personalityJson**：
 * 里面还有 styles / sliders / longDoc 等 PromptAssembler 在用的字段，整体重编码会把
 * 未知字段和键顺序弄丢（旧版本写进去的东西可能就是这个版本不认识的）。
 */
object RelationCodec {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 读取。
     * @param personalityJson 输入参数 personalityJson
     */
    fun read(personalityJson: String): RelationProfile {
        val obj = runCatching { json.parseToJsonElement(personalityJson) as JsonObject }.getOrNull()
            ?: return RelationProfile()
        /**
         * 转换为字符串。
         * @param key 键名
         */
        fun str(key: String) = runCatching { obj[key]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        val kindRaw = str(RelationProfile.KEY_KIND)
        return RelationProfile(
            kind = RelationKind.fromKey(kindRaw),
            companionGender = str(RelationProfile.KEY_COMPANION_GENDER),
            userGender = str(RelationProfile.KEY_USER_GENDER),
            customLabel = RelationKind.customText(kindRaw),
        )
    }

    /**
     * 把关系档案写回 personalityJson，**保留其他所有字段**。
     *
     * 只写关系类型与性别；历史遗留的好感度 / 补充设定键由 v19→v20 数据库迁移清理，
     * 这里不再写入也不主动删未知字段，避免误伤其他设置。
     */
    fun write(personalityJson: String, profile: RelationProfile): String {
        val obj = runCatching { json.parseToJsonElement(personalityJson) as JsonObject }.getOrNull()
            ?: JsonObject(emptyMap())
        val merged = LinkedHashMap(obj)
        merged[RelationProfile.KEY_KIND] = JsonPrimitive(
            RelationKind.encode(profile.kind, profile.customLabel),
        )
        // 性别：空就是不指定，别写一个空字符串占位
        for ((key, value) in listOf(
            RelationProfile.KEY_COMPANION_GENDER to profile.companionGender,
            RelationProfile.KEY_USER_GENDER to profile.userGender,
        )) {
            if (value.isBlank()) merged.remove(key) else merged[key] = JsonPrimitive(value)
        }
        return JsonObject(merged).toString()
    }

    /**
     * 老备份 / 老导入兼容：以前只有 `relationshipStage`（初识/熟悉/亲密/稳定），
     * 按它给一个合理的关系称谓，别让老角色直接变成「陌生人」。
     */
    fun legacyStageFrom(stage: String): RelationProfile = RelationProfile(
        kind = when (stage) {
            "稳定" -> RelationKind.LOVER
            "亲密" -> RelationKind.FRIEND
            "熟悉" -> RelationKind.FRIEND
            else -> RelationKind.STRANGER
        },
    )

    /**
     * 关系档案里**不会随聊天变化**的部分：性别、称谓、分寸说明。
     *
     * 单独拆出来是为了**缓存前缀**。DeepSeek 按「输入前缀匹配」算缓存命中，
     * 命中价只有未命中的 1/50。关系称谓是用户设定的稳定内容，可以安全地留在稳定区；
     * 角色编辑页改一次称谓，后面风格 / 规范 / 边界的缓存才会失效，这是预期行为。
     */
    fun stablePartOfPrompt(profile: RelationProfile): String = PromptTemplates.render(
        "relation_stable",
        relationCommonModel(profile),
    )

    /** 稳定区两个模板共用的变量；性别那一列交给 Gender 统一生成，这里只负责取值。 */
    private fun relationCommonModel(profile: RelationProfile) = mapOf(
        "selfGender" to Gender.describeSelf(profile.companionGender),
        "otherGender" to Gender.describeOther(profile.userGender),
        "kindLabel" to profile.displayKindLabel,
        "kindHint" to if (profile.kind == RelationKind.CUSTOM) {
            // 自定义关系：分寸完全按用户写的字，不套预设那句「闺蜜该怎样」的说明。
            "（这是你自己设定的关系，具体分寸按你写的来）"
        } else {
            profile.kind.hint
        },
    )

    /**
     * 告诉模型「你可以调整自己的关系」这件事的用法说明。
     *
     * 协议是 JSON 的 `relation` 字段（见 PromptAssembler 的输出格式），
     * 这里只补策略细节：**别滥用**、**改类型要给理由**、**用户看不到这个字段**。
     * 自定义关系（CUSTOM）是用户亲手写的称谓，AI 不许改类型——相当于对该角色强制
     * allowKindChange=false，和全局 [RelationPolicy.locked] 语义一致。
     */
    fun directiveInstruction(
        policy: RelationPolicy,
    ): String {
        val effective = if (policy.locked) {
            policy.copy(allowKindChange = false)
        } else {
            policy
        }
        return PromptTemplates.render(
            "relation_directive",
            mapOf(
                "locked" to effective.locked,
                "allowKind" to effective.allowKindChange,
                // 自定义关系由用户独占，不进 AI 可改的候选列表。
                "kinds" to RelationKind.entries.filter { it != RelationKind.CUSTOM }
                    .joinToString("、") { it.name },
            ),
        )
    }
}
