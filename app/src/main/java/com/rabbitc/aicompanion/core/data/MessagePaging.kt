package com.rabbitc.aicompanion.core.data

/**
 * 聊天记录懒加载口径。
 *
 * 进聊天页只取最近 [INITIAL_LIMIT] 条；用户往上滑到顶部时再往前翻 [PAGE_STEP] 条，
 * 可以反复翻。这样长会话不必一次把几百条消息读进内存、也不必全量渲染。
 *
 * 这里只放纯函数，DAO / ViewModel / 界面共用一套数字，方便 JVM 单测锁定口径。
 */
object MessagePaging {

    /** 首屏条数。 */
    const val INITIAL_LIMIT = 20

    /** 每次上滑增加的条数。 */
    const val PAGE_STEP = 30

    /**
     * 当前窗口 [loaded] 之上还有没有更早的消息。
     * [total] 由 DAO 的 COUNT 给出；两者相等说明已经翻到头。
     */
    fun hasMore(total: Int, loaded: Int): Boolean = total > loaded

    /** 上一次窗口大小 → 下一次窗口大小，单调增且有上限保护。 */
    fun nextLimit(current: Int): Int = (current + PAGE_STEP).coerceAtMost(Int.MAX_VALUE - PAGE_STEP)
}
