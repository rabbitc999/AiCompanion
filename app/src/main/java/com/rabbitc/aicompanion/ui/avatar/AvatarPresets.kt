package com.rabbitc.aicompanion.ui.avatar

import com.rabbitc.aicompanion.R

/**
 * 角色 / 用户的性别。四个选项：男 / 女 / 自定义 / 秘密，**默认「秘密」**。
 *
 * - 「秘密」= 还没说、也不想被替它说。prompt 里明确要求**不要猜**，需要第三人称时用「TA」。
 *   默认落在这一项而不是「男」或「女」：猜错一次，之后每句话都得靠用户去纠。
 * - 「自定义」= 用户自己填几个字（「非二元」「跨性别」……）。存的不是枚举名，而是
 *   `CUSTOM:那几个字`（见 [customKey]），所以档案、备份、分享包都只是多带一个字符串，
 *   不需要为它再加一个字段。
 *
 * **它只是一条设定，不参与关系类型的选择**：基友不一定是男生，闺蜜不一定是女生。
 * 性别只影响两件事——头像预设的默认推荐、以及注入 prompt 的那一句。
 */
enum class Gender(val label: String) {
    MALE("男"),
    FEMALE("女"),
    CUSTOM("自定义"),
    SECRET("秘密"),
    ;

    companion object {
        /** 自定义性别在存储里的前缀。 */
        const val CUSTOM_PREFIX = "CUSTOM:"

        /**
         * 自定义性别最多几个字。
         *
         * 这句话要进 prompt，而 prompt 按 token 花钱：「非二元」是设定，
         * 「我是一个不太想被归类的跨性别者请理解我」就变成让模型念句子了。
         */
        const val CUSTOM_MAX = 10

        /**
         * 把存储值解析成选项。
         *
         * 空串、以及旧版本留下的 `OTHER`，一律落到 [SECRET]：**「没设过」和「不想说」
         * 在行为上是同一件事**——都不该被模型替用户假定一个性别。
         */
        fun fromKey(raw: String?): Gender {
            val value = raw.orEmpty().trim()
            if (value.startsWith(CUSTOM_PREFIX)) return CUSTOM
            return entries.firstOrNull { it.name.equals(value, true) } ?: SECRET
        }

        /** 自定义性别的正文；不是自定义就是空串。 */
        fun customText(raw: String?): String =
            raw.orEmpty().trim()
                .takeIf { it.startsWith(CUSTOM_PREFIX) }
                ?.removePrefix(CUSTOM_PREFIX)
                ?.trim()
                .orEmpty()

        /** 自定义性别写进档案 / 偏好的值。 */
        fun customKey(text: String): String = CUSTOM_PREFIX + text.trim().take(CUSTOM_MAX)

        /** 「选项 + 自定义文本」→ 要落库的那串值。 */
        fun encode(gender: Gender, text: String): String =
            if (gender == CUSTOM) customKey(text) else gender.name

        /** 展示文案：自定义显示用户自己填的那几个字（没填就退回「自定义」）。 */
        fun labelOf(raw: String?): String = customText(raw).ifEmpty { fromKey(raw).label }

        /** 老数据没存性别时按头像预设猜：偏男性预设就猜男，偏女性就猜女，其余算秘密。 */
        fun fromAvatar(avatarRef: String?): Gender = when {
            avatarRef?.startsWith("m") == true -> MALE
            avatarRef?.startsWith("f") == true -> FEMALE
            else -> SECRET
        }

        /** prompt 里「你的性别」那一行：自称与第三人称一起说清。 */
        fun describeSelf(raw: String?): String = when (fromKey(raw)) {
            MALE -> "男（自称「我」，第三人称用「他」）"
            FEMALE -> "女（自称「我」，第三人称用「她」）"
            CUSTOM -> "${labelOf(raw)}（自称「我」，第三人称用「TA」）"
            SECRET -> "秘密（不必交代，也不要猜测；需要第三人称时用「TA」）"
        }

        /** prompt 里「对方的性别」那一行。 */
        fun describeOther(raw: String?): String = when (fromKey(raw)) {
            MALE -> "男（第三人称用「他」）"
            FEMALE -> "女（第三人称用「她」）"
            CUSTOM -> "${labelOf(raw)}（第三人称用「TA」）"
            SECRET -> "秘密（不要打听、不要猜测；需要第三人称时用「TA」）"
        }
    }
}

/**
 * 角色头像预设。
 *
 * 共 5 张，全部是 drawable-nodpi 下的 PNG 插画（见 README 头像素材说明）：
 * - `m1/m2`：两张日系水彩风男性头像（`avatar_3/4`，AI 生成）；
 * - `f1/f2`：两张日系水彩风女性头像（`avatar_1/2`）；
 * - `bunny`：APP 图标那只抱爱心的兔子（`avatar_user`），归中性。
 *
 * 早先那批程序化矢量头像（avatar_m / avatar_f / avatar_n 系列，见 tools/gen_avatars.py）已全部移除：
 * 画风不统一，而且和新插画摆在一起很跳。老角色表里指向这批头像的引用由
 * **数据库迁移 v16→v17**（`AvatarMigrator`）按性别随机重映射到上面 5 张 PNG。
 *
 * key 沿用 `m` / `f` / 其余 的前缀约定，[Gender.fromAvatar] 仍能靠前缀推断老数据的性别。
 * 角色表里的 `avatarUri` 存**预设 key**（如 `"m2"`）；为空时按角色 id 取模，
 * 保证老数据也有稳定头像。
 */
object AvatarPresets {

    /**
     * 一张可选头像。
     *
     * [gender] 只用来在界面上分组推荐——**中性头像的 gender 是 null**：
     * 性别选项里已经没有「其他」这一项了（现在是 男/女/自定义/秘密），
     * 但「这张图偏中性」这件事仍然要表达，否则它只能被硬塞进男或女。
     */
    data class Preset(val key: String, val res: Int, val gender: Gender?)

    private val male = listOf(
        Preset("m1", R.drawable.avatar_3, Gender.MALE),   // 日系水彩·暖桃色
        Preset("m2", R.drawable.avatar_4, Gender.MALE),   // 日系水彩·薄荷绿
    )

    private val female = listOf(
        Preset("f1", R.drawable.avatar_1, Gender.FEMALE), // 日系水彩·长发
        Preset("f2", R.drawable.avatar_2, Gender.FEMALE), // 日系水彩·短发
    )

    private val neutral = listOf(
        Preset("bunny", R.drawable.avatar_user, null),    // APP 图标：抱爱心的兔子
    )

    /**
     * 性别未定（自定义 / 秘密）时的候选：一女、一男、一只兔子。
     *
     * 不把所有头像都摊开：既然角色本身不预设性别，就只给一张偏女、一张偏男
     * 加一张中性的，避免用户在这三档里还要在四张人脸之间挑。
     */
    private val genderless = listOf(female[1], male[0], neutral[0])

    /** 全部可选头像，顺序即展示顺序（老的插画在前，用户已有的选择不会跳位）。 */
    val all: List<Preset> = male + female + neutral

    val size: Int get() = all.size

    /** 用户自己的头像（APP 图标：抱爱心的兔子）；可在设置页换成相册图片。 */
    val user: Int = R.drawable.avatar_user

    /**
     * at相关处理。
     *
     * @param index 索引
     * @return Int 类型结果
     */
    fun at(index: Int): Int = all[((index % size) + size) % size].res

    /**
     * byKey相关处理。
     *
     * @param key 键
     * @return Preset? 类型结果
     */
    fun byKey(key: String?): Preset? = all.firstOrNull { it.key == key }

    /**
     * 创建 / 编辑角色页按性别给出的候选头像。
     *
     * 男 / 女：本性别两张 + 兔子；自定义 / 秘密：只给 avatar_2（女）、avatar_3（男）和兔子。
     */
    fun forGender(gender: Gender): List<Preset> = when (gender) {
        Gender.MALE -> male + neutral
        Gender.FEMALE -> female + neutral
        Gender.CUSTOM, Gender.SECRET -> genderless
    }

    /** 按角色 id 取默认头像。 */
    fun forCompanion(companionId: Long): Int = at((companionId % size).toInt())

    /**
     * 优先用角色自己选的预设 key；没有则按 id 取模。
     *
     * 兼容两代存法：老数据存的是下标字符串 `"0".."3"`，新数据存 key（`"m2"`）。
     * key 在 `all` 里按顺序，所以老的下标同时也等价于 `at(index)`。
     */
    fun resolve(companionId: Long, avatarRef: String?): Int {
        val key = avatarRef?.trim().orEmpty()
        if (key.isEmpty()) return forCompanion(companionId)
        byKey(key)?.let { return it.res }
        // 查不到的 key（被移除的矢量头像 / 老数字下标）：按 id 取模重新分配一张，
        // 千万别返回 0（那会让老角色的头像变成空白）。
        // 正常路径下 v16→v17 迁移已经把这些引用换成新 key；这里是给迁移没覆盖到的
        // 边缘数据（如迁移后导入的老备份）兜底。
        return forCompanion(companionId)
    }
}
