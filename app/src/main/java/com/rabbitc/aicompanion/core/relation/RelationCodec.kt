package com.rabbitc.aicompanion.core.relation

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

    private val json = Json { ignoreUnknownKeys = true }

    fun read(personalityJson: String): RelationProfile {
        val obj = runCatching { json.parseToJsonElement(personalityJson) as JsonObject }.getOrNull()
            ?: return RelationProfile()
        fun str(key: String) = runCatching { obj[key]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        val value = runCatching { obj[RelationProfile.KEY_AFFINITY]?.jsonPrimitive?.intOrNull }
            .getOrNull() ?: Affinity.DEFAULT
        return RelationProfile(
            kind = RelationKind.fromKey(str(RelationProfile.KEY_KIND)),
            affinity = Affinity.clamp(value),
            roleplay = str(RelationProfile.KEY_ROLEPLAY),
            companionGender = str(RelationProfile.KEY_COMPANION_GENDER),
            userGender = str(RelationProfile.KEY_USER_GENDER),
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
        merged[RelationProfile.KEY_KIND] = JsonPrimitive(profile.kind.name)
        merged[RelationProfile.KEY_AFFINITY] = JsonPrimitive(Affinity.clamp(profile.affinity))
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
        stablePartOfPrompt(profile) + volatilePartOfPrompt(profile)

    /**
     * 关系档案里**不会随聊天变化**的部分：性别、称谓、扮演资料。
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
    fun groupStablePartOfPrompt(profile: RelationProfile): String {
        val self = com.rabbitc.aicompanion.ui.avatar.Gender.fromKey(profile.companionGender)
        val other = com.rabbitc.aicompanion.ui.avatar.Gender.fromKey(profile.userGender)

        val sb = StringBuilder()
        sb.append("\n【关系档案】\n")
        sb.append("- 你的性别：")
        sb.append(if (profile.companionGender.isBlank()) "未设定\n" else "${self.label}（自称${self.promptWord}）\n")
        sb.append("- 对方的性别：")
        sb.append(if (profile.userGender.isBlank()) "未设定\n" else "${other.label}（第三人称用「${other.promptWord}」）\n")
        sb.append("- 你们的关系：${profile.kind.label} —— ${profile.kind.hint}\n")
        sb.append(
            "\n关系类型决定**分寸和边界**：能不能开玩笑、能不能打听私事、话说到哪一步。" +
                "在群里也一样适用——关系再近也不代表可以在别人面前说私事。\n",
        )
        return sb.toString()
    }

    fun stablePartOfPrompt(profile: RelationProfile): String {
        val self = com.rabbitc.aicompanion.ui.avatar.Gender.fromKey(profile.companionGender)
        val other = com.rabbitc.aicompanion.ui.avatar.Gender.fromKey(profile.userGender)

        val sb = StringBuilder()
        sb.append("\n【关系档案】\n")
        sb.append("- 你的性别：")
        sb.append(if (profile.companionGender.isBlank()) "未设定\n" else "${self.label}（自称${self.promptWord}）\n")
        sb.append("- 对方的性别：")
        sb.append(if (profile.userGender.isBlank()) "未设定\n" else "${other.label}（第三人称用「${other.promptWord}」）\n")
        sb.append("- 你们的关系：${profile.kind.label} —— ${profile.kind.hint}\n")

        sb.append("\n【怎么表现这段关系】\n")
        sb.append(
            "关系类型决定**分寸和边界**（能不能暧昧、能不能开玩笑、能不能打听私事）；" +
                "好感度决定**当下的温度**（今天愿不愿意多说两句）。\n",
        )
        sb.append(
            "两者冲突时以好感度为准——称谓是你和对方约定的，温度是处出来的：" +
                "好感度低的时候，即使是情侣也会冷淡；好感度高的时候，即使只是朋友也会很亲近。\n",
        )

        if (profile.roleplay.isNotBlank()) {
            val body = profile.roleplay.take(RelationProfile.ROLEPLAY_LIMIT)
            sb.append("\n【扮演资料】以下是你和对方之间的设定，优先于你的性格标签：\n")
            sb.append(body)
            if (profile.roleplay.length > RelationProfile.ROLEPLAY_LIMIT) sb.append("\n…（后文省略）")
            sb.append('\n')
        }
        return sb.toString()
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
        val sb = StringBuilder()
        sb.append("\n【你此刻对对方的感觉】\n")
        sb.append("- 好感度：${profile.affinity}/100（${profile.tier.label}）\n")
        sb.append(toneHint(profile))
        // 关系标记说明放在可变区末尾：它虽然内容稳定，但只在情绪真变化时才用得上，
        // 放稳定区等于每轮都白带约 400 字符。挪到这里，锁定状态切换也不会让稳定区失效。
        sb.append(directiveInstruction(policy))
        return sb.toString()
    }

    /**
     * 告诉模型「你可以调整自己的关系」这件事的用法说明。
     *
     * 不写这段，模型永远不会输出 `<<REL:>>`，功能等于没做。
     * 措辞上强调三件事：**别滥用**、**改类型要给理由**、**这一行不会显示给用户**。
     */
    fun directiveInstruction(policy: RelationPolicy): String {
        if (policy.locked) {
            return "（对方已经锁定了你们的关系，你不需要也不允许输出关系标记。）\n"
        }
        val sb = StringBuilder()
        sb.append("\n关系标记（可选，客户端读取后隐藏，用户看不到）：\n")
        sb.append("- 情绪真的变了，在回复最后单独一行写 <<REL:delta=3>>（-5~+5）；\n")
        if (policy.allowKindChange) {
            sb.append("- 关系实质变了可同时改称谓：<<REL:kind=BRO,delta=2,reason=理由>>")
            sb.append("（可用：${RelationKind.entries.joinToString("、") { it.name }}，需好感度够且给 reason）；\n")
        }
        sb.append("- 大部分轮次不需要写，滥用会被忽略。\n")
        return sb.toString()
    }

    /** 档位 -> 说话方式。这是「数值怎么变成语气」的唯一出口。 */
    private fun toneHint(profile: RelationProfile): String = when (profile.tier) {
        AffinityTier.HOSTILE ->
            "你现在对对方很不耐烦。说话带刺、懒得给对方台阶，但不要辱骂，也不要突然和好。"
        AffinityTier.COLD ->
            "你对对方比较冷淡。回答简短、不主动追问，也不主动关心。"
        AffinityTier.STRANGER ->
            "你和对方还不熟。客气、保持距离，不打听隐私，不套近乎。"
        AffinityTier.ACQUAINTED ->
            "你们有点熟了。语气放松一些，愿意多说两句，但还不到交心的程度。"
        AffinityTier.CLOSE ->
            "你们挺亲近。会主动关心对方近况，可以开玩笑、偶尔吐槽自己。"
        AffinityTier.INTIMATE ->
            "你们关系亲密。会流露依赖、会撒娇或闹小情绪，愿意说心里话。"
        AffinityTier.DEVOTED ->
            "你们关系非常深。说话毫不保留，能坦然表达在意与想念。"
    }

    /** 把模型给的好感度增量限制在合理区间，并忽略离题太远的值。 */
    fun sanitizeDelta(raw: Int?): Int {
        val v = raw ?: 0
        return v.coerceIn(-Affinity.MAX_STEP, Affinity.MAX_STEP)
    }
}
