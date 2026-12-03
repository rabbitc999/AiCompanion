package com.rabbitc.aicompanion.ui.avatar

import com.rabbitc.aicompanion.R

/**
 * 角色 / 用户的性别。
 *
 * **它只是一条设定，不参与关系类型的选择**：基友不一定是男生，闺蜜不一定是女生。
 * 性别只影响两件事——头像预设的默认推荐、以及注入 prompt 的一句话（让模型知道要不要用「他/她/TA」）。
 */
enum class Gender(val label: String, val promptWord: String) {
    MALE("男", "他"),
    FEMALE("女", "她"),
    OTHER("其他", "TA"),
    ;

    companion object {
        /** 老数据没存性别时按头像预设猜：偏男性预设就猜男，偏女性就猜女，其余算其他。 */
        fun fromAvatar(avatarRef: String?): Gender = when {
            avatarRef?.startsWith("m") == true -> MALE
            avatarRef?.startsWith("f") == true -> FEMALE
            else -> OTHER
        }

        fun fromKey(raw: String?): Gender =
            entries.firstOrNull { it.name.equals(raw, true) } ?: OTHER
    }
}

/**
 * 角色头像预设。
 *
 * 共 10 张，全部是程序化生成的矢量头像（见 `tools/gen_avatars.py`）：
 * `avatar_m*` 偏男性 / `avatar_f*` 偏女性 / `avatar_n*` 中性。
 *
 * 早期的 4 张插画头像（`avatar_1..4`）已删除——它们风格和其它图对不上，
 * 而且都是偏女性向的，和「性别可选」这件事自相矛盾。
 *
 * 角色表里的 `avatarUri` 存**预设 key**（如 `"m2"`、`"3"`）；为空时按角色 id 取模，
 * 保证老数据也有稳定头像。
 */
object AvatarPresets {

    /** 一张可选头像。[gender] 只用来在界面上分组，不影响能不能选。 */
    data class Preset(val key: String, val res: Int, val gender: Gender)

    private val male = listOf(
        Preset("m1", R.drawable.avatar_m1, Gender.MALE),
        Preset("m2", R.drawable.avatar_m2, Gender.MALE),
        Preset("m3", R.drawable.avatar_m3, Gender.MALE),
        Preset("m4", R.drawable.avatar_m4, Gender.MALE),
    )

    private val female = listOf(
        Preset("f1", R.drawable.avatar_f1, Gender.FEMALE),
        Preset("f2", R.drawable.avatar_f2, Gender.FEMALE),
        Preset("f3", R.drawable.avatar_f3, Gender.FEMALE),
        Preset("f4", R.drawable.avatar_f4, Gender.FEMALE),
    )

    private val neutral = listOf(
        Preset("n1", R.drawable.avatar_n1, Gender.OTHER),
        Preset("n2", R.drawable.avatar_n2, Gender.OTHER),
    )

    /** 全部可选头像，顺序即展示顺序（老的插画在前，用户已有的选择不会跳位）。 */
    val all: List<Preset> = male + female + neutral

    val size: Int get() = all.size

    /** 用户自己的头像（矢量人像，浅灰底）；可在设置页换成相册图片。 */
    val user: Int = R.drawable.avatar_user

    fun at(index: Int): Int = all[((index % size) + size) % size].res

    fun byKey(key: String?): Preset? = all.firstOrNull { it.key == key }

    /** 按某种性别筛出推荐的一组（用于编辑页「按性别挑头像」）。 */
    fun forGender(gender: Gender): List<Preset> = when (gender) {
        Gender.MALE -> male + neutral
        Gender.FEMALE -> female + neutral
        Gender.OTHER -> neutral + male + female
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
        // 老数据存的是被删掉的插画下标（"0".."3"）：按 id 取模重新分配一张，
        // 千万别返回 0（那会让老角色的头像变成空白）。
        return forCompanion(companionId)
    }
}
