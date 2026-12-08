package com.rabbitc.aicompanion.ui.group

import com.rabbitc.aicompanion.core.data.db.GroupRole

/**
 * 群里四种作用的界面文案。
 *
 * 角色枚举本身在 core/data/db，只有业务语义；这里是给用户看的说明，
 * 建群页和「在群里的作用」选择页共用同一份，避免两处文案各写各的。
 */
object GroupRoleOptions {

    val all: List<String> get() = GroupRole.ALL

    fun label(role: String): String = GroupRole.label(role)

    /** 一句话说明这个作用在群里到底怎么表现。 */
    fun description(role: String): String = when (role) {
        GroupRole.HOST -> "主动参与，全员沉默时优先被点名"
        GroupRole.MEMBER -> "主动参与"
        GroupRole.LURKER -> "平时不说话，被 @ 才回"
        else -> "纯挂名，不进别人的上下文"
    }

    /** 单选列表里的一行完整文案：主持人：主动参与…… */
    fun fullLabel(role: String): String = "${label(role)}：${description(role)}"
}
