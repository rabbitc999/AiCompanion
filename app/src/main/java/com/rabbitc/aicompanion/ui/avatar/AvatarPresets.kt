package com.rabbitc.aicompanion.ui.avatar

import com.rabbitc.aicompanion.R

/**
 * 角色头像预设。
 *
 * 「AI 形象」由内置的 4 张插画头像提供，展示统一走圆角矩形
 * （ShapeableImageView + ShapeAppearance.Metro.Avatar）。
 *
 * 角色表里的 `avatarUri` 存预设下标（字符串，如 "2"）；
 * 为空时按角色 id 取模，保证老数据也有稳定头像。
 */
object AvatarPresets {

    private val aiAvatars = intArrayOf(
        R.drawable.avatar_1,
        R.drawable.avatar_2,
        R.drawable.avatar_3,
        R.drawable.avatar_4,
    )

    /** 用户自己的头像（矢量人像，浅灰底）；可在设置页换成相册图片。 */
    val user: Int = R.drawable.avatar_user

    val size: Int get() = aiAvatars.size

    fun at(index: Int): Int = aiAvatars[((index % size) + size) % size]

    /** 按角色 id 取默认头像。 */
    fun forCompanion(companionId: Long): Int = at((companionId % size).toInt())

    /** 优先用角色自己选的预设下标，没有则回落到按 id 取模。 */
    fun resolve(companionId: Long, avatarRef: String?): Int {
        val index = avatarRef?.trim()?.toIntOrNull()
        return if (index != null && index in 0 until size) at(index) else forCompanion(companionId)
    }
}
