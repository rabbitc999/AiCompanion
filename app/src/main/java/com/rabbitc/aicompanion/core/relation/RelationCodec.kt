package com.rabbitc.aicompanion.core.relation

import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates
import com.rabbitc.aicompanion.ui.avatar.Gender

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * 关系档案在 `personalityJson` 里的读写。
 *
 * 读写都用「读 -> 改 -> 写回一个 JSON 对象」的方式，**不重写整个 personalityJson**：
 * 里面还有 styles / sliders / longDoc 等 PromptAssembler 在用的字段，整体重编码会把
 * 未知字段和键顺序弄丢（旧版本写进去的东西可能就是这个版本不认识的）。
 */
object RelationCodec {

    private const val KEY_COOLDOWN_TARGET = "relationCooldownTarget"
    private const val KEY_COOLDOWN_TURNS = "relationCooldownTurns"

    private val json = Json { ignoreUnknownKeys = true }

    fun read(personalityJson: String): RelationProfile {
        val obj = runCatching { json.parseToJsonElement(personalityJson) as JsonObject }.getOrNull()
            ?: return RelationProfile()
        fun str(key: String) = runCatching { obj[key]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        val value = runCatching { obj[RelationProfile.KEY_AFFINITY]?.jsonPrimitive?.intOrNull }
            .getOrNull() ?: Affinity.DEFAULT
        val stability = runCatching { obj[RelationProfile.KEY_STABILITY]?.jsonPrimitive?.intOrNull }
            .getOrNull() ?: 0
        val cooldownTarget = RelationKind.entries.firstOrNull {
            it.name.equals(str(KEY_COOLDOWN_TARGET), true)
        }
        val cooldownTurns = runCatching { obj[KEY_COOLDOWN_TURNS]?.jsonPrimitive?.intOrNull }
            .getOrNull() ?: 0
        val kindRaw = str(RelationProfile.KEY_KIND)
        return RelationProfile(
            kind = RelationKind.fromKey(kindRaw),
            affinity = Affinity.clamp(value),
            stability = stability.coerceIn(0, Affinity.STABILITY_MAX),
            roleplay = str(RelationProfile.KEY_ROLEPLAY),
            companionGender = str(RelationProfile.KEY_COMPANION_GENDER),
            userGender = str(RelationProfile.KEY_USER_GENDER),
            cooldown = CooldownState(
                target = cooldownTarget,
                turns = if (cooldownTarget == null) 0 else cooldownTurns.coerceAtLeast(0),
            ),
            customLabel = RelationKind.customText(kindRaw),
        )
    }

    /**
     * 把关系档案写回 personalityJson，**保留其他所有字段**。
     *
     * 注意：这里故意不清理旧的 `relationshipStage`——那个字段由 PromptAssembler 兼容读取，
     * 迁移期间两套并存（见 [legacyStageFrom]）。
     */
    fun write(personalityJson: String, profile: RelationProfile): String {
        val obj = runCatching { json.parseToJsonElement(personalityJson) as JsonObject }.getOrNull()
            ?: JsonObject(emptyMap())
        val merged = LinkedHashMap(obj)
        merged[RelationProfile.KEY_KIND] = JsonPrimitive(
            RelationKind.encode(profile.kind, profile.customLabel),
        )
        merged[RelationProfile.KEY_AFFINITY] = JsonPrimitive(Affinity.clamp(profile.affinity))
        // 稳定度只在真正启用（≥45 或有累积）时写，避免给新角色塞一堆 0 字段
        if (profile.stability > 0 || profile.affinity >= Affinity.STABILITY_START) {
            merged[RelationProfile.KEY_STABILITY] = JsonPrimitive(
                profile.stability.coerceIn(0, Affinity.STABILITY_MAX),
            )
        } else {
            merged.remove(RelationProfile.KEY_STABILITY)
        }
        if (profile.roleplay.isBlank()) {
            merged.remove(RelationProfile.KEY_ROLEPLAY)
        } else {
            merged[RelationProfile.KEY_ROLEPLAY] = JsonPrimitive(profile.roleplay)
        }
        // 性别：空就是不指定，别写一个空字符串占位
        for ((key, value) in listOf(
            RelationProfile.KEY_COMPANION_GENDER to profile.companionGender,
            RelationProfile.KEY_USER_GENDER to profile.userGender,
        )) {
            if (value.isBlank()) merged.remove(key) else merged[key] = JsonPrimitive(value)
        }
        // 隐藏冷静期：只在激活时写，退出后彻底删除，不留残留字段
        if (profile.cooldown.active) {
            merged[KEY_COOLDOWN_TARGET] = JsonPrimitive(profile.cooldown.target!!.name)
            merged[KEY_COOLDOWN_TURNS] = JsonPrimitive(profile.cooldown.turns)
        } else {
            merged.remove(KEY_COOLDOWN_TARGET)
            merged.remove(KEY_COOLDOWN_TURNS)
        }
        return JsonObject(merged).toString()
    }

    /**
     * 老数据兼容：以前只有 `relationshipStage`（初识/熟悉/亲密/稳定），
     * 第一次打开时按它给一个合理的初始关系，别让老用户升级完全变成「陌生人」。
     */
    fun legacyStageFrom(stage: String): RelationProfile {
        val (kind, affinity) = when (stage) {
            "稳定" -> RelationKind.LOVER to 85
            "亲密" -> RelationKind.FRIEND to 70
            "熟悉" -> RelationKind.FRIEND to 45
            else -> RelationKind.STRANGER to Affinity.DEFAULT
        }
        return RelationProfile(kind, affinity)
    }

    /**
     * 把「关系档案」翻译成一段 system 提示。
     *
     * 这里的口径很关键：
     * - **类型**决定分寸（情侣能暧昧，陌生人不能打听私事）；
     * - **档位**决定温度（同一个闺蜜，好感度低时会敷衍，高时会依赖）；
     * - 两者冲突时以**档位**为准——关系称谓是用户设的，温度是实际处出来的。
     */
    fun describeForPrompt(profile: RelationProfile): String =
        stablePartOfPrompt(profile) + roleplayPartOfPrompt(profile) + volatilePartOfPrompt(profile)

    /**
     * 关系档案里**不会随聊天变化**的部分：性别、称谓。
     * 扮演资料单独见 [roleplayPartOfPrompt]，由调用方决定放稳定还是动态区。
     *
     * 单独拆出来是为了**缓存前缀**。DeepSeek 按「输入前缀匹配」算缓存命中，
     * 命中价只有未命中的 1/50。原来整段档案（含好感度数值）排在 system prompt 第 2 段，
     * 好感度每轮都可能被 AI 改，一改就把它后面的风格、规范、边界、记忆全部作废，
     * 按未命中价重新计费——实测 3,550 万未命中 tokens 花了全天 64% 的钱。
     *
     * 现在的口径：**会变的放最后，不变的放前面。**
     */
    /**
     * 群聊版的稳定片段：**只留「分寸」，不要「温度」**。
     *
     * 私聊里「好感度决定当下的温度（今天愿不愿意多说两句）」是核心口径，
     * 但群聊里各成员之间的亲疏由各自的立场决定，跟「今天愿不愿意说」无关。
     * 群里的温度由 prompt 末尾的【你此刻对对方的感觉】单独负责。
     *
     * 另外**不含扮演资料**：群聊复用 `GroupProfile.setting`（这个群的世界观），
     * 每个成员的角色扮演资料已经在群档案之外，重复注入会挤爆上下文。
     */
    fun groupStablePartOfPrompt(profile: RelationProfile): String = PromptTemplates.render(
        "relation_group_stable",
        relationCommonModel(profile),
    )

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
     * 扮演资料单独抽出来：它容易被频繁修改，不能留在稳定前缀里。
     *
     * `describeForPrompt` 仍按「稳定 → 扮演 → 好感度」拼接；
     * 真正的聊天请求由 [PromptAssembler] 把它放到动态区最前。
     */
    fun roleplayPartOfPrompt(profile: RelationProfile): String {
        if (profile.roleplay.isBlank()) return ""
        // 用户要求不截断：整段注入，长度由保存上限和服务商上下文决定
        return PromptTemplates.render("relation_roleplay", mapOf("roleplay" to profile.roleplay))
    }

    /**
     * 关系档案里**每轮都可能变**的部分：好感度数值 + 由档位决定的语气。
     *
     * 必须排在 system prompt 的**最后**——放前面会让后面所有段落无法命中缓存。
     * 内容本身没变（模型照样能同时看到称谓和好感度），只是位置挪到末尾。
     */
    fun volatilePartOfPrompt(
        profile: RelationProfile,
        policy: RelationPolicy = RelationPolicy(),
    ): String {
        val tier = profile.tier
        // trimEnd 去掉模板末尾换行；directiveInstruction 自带前导 \n，拼起来与原文的
        // 「好感度行 → 语气句 → \nrelation 字段」逐字一致。
        val head = PromptTemplates.render(
            "relation_volatile",
            mapOf(
                "affinity" to profile.affinity,
                "tierLabel" to profile.displayTierLabel,
                "stabilityOn" to (profile.affinity >= Affinity.STABILITY_START),
                "stability" to profile.stability,
                "affinityMaxed" to (profile.affinity >= Affinity.MAX),
                "toneHostile" to (tier == AffinityTier.HOSTILE),
                "toneCold" to (tier == AffinityTier.COLD),
                "toneStranger" to (tier == AffinityTier.STRANGER),
                "toneAcquainted" to (tier == AffinityTier.ACQUAINTED),
                "toneClose" to (tier == AffinityTier.CLOSE),
                "toneIntimate" to (tier == AffinityTier.INTIMATE),
                "toneDevoted" to (tier == AffinityTier.DEVOTED),
                "inCooldown" to profile.cooldown.active,
            ),
        ).trimEnd()
        // 关系标记说明放在可变区末尾：它虽然内容稳定，但只在情绪真变化时才用得上，
        // 放稳定区等于每轮都白带约 400 字符。挪到这里，锁定状态切换也不会让稳定区失效。
        // 自定义关系（CUSTOM）是用户亲手写的称谓，AI 不许改类型——相当于对该角色强制
        // allowKindChange=false，但好感度照常浮动（和全局 locked 不同，locked 是连数值都不动）。
        val effective = if (profile.kind == RelationKind.CUSTOM) {
            policy.copy(allowKindChange = false)
        } else {
            policy
        }
        return head + directiveInstruction(effective, profile.affinity)
    }

    /**
     * 告诉模型「你可以调整自己的关系」这件事的用法说明。
     *
     * 协议已经改成 JSON 的 `relation` 字段（见 PromptAssembler 的输出格式），
     * 这里只补策略细节：**别滥用**、**改类型要给理由**、**用户看不到这个字段**。
     */
    fun directiveInstruction(
        policy: RelationPolicy,
        affinity: Int = Affinity.DEFAULT,
    ): String = PromptTemplates.render(
        "relation_directive",
        mapOf(
            "locked" to policy.locked,
            "maxStep" to Affinity.AI_MAX_STEP,
            "allowKind" to policy.allowKindChange,
            "affinityMaxed" to (affinity >= Affinity.MAX),
            // 自定义关系由用户独占，不进 AI 可改的候选列表。
            "kinds" to RelationKind.entries.filter { it != RelationKind.CUSTOM }
                .joinToString("、") { it.name },
        ),
    )

    /**
     * 把模型给的好感度增量限制在合理区间。
     *
     * 用 [Affinity.AI_MAX_STEP] 而不是手动按钮的 [Affinity.MAX_STEP]：
     * 允许关系突然升温 / 急转直下，但不允许一轮就到顶。
     */
    fun sanitizeDelta(raw: Int?): Int {
        val v = raw ?: 0
        return v.coerceIn(-Affinity.AI_MAX_STEP, Affinity.AI_MAX_STEP)
    }
}
