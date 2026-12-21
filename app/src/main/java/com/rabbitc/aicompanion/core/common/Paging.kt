package com.rabbitc.aicompanion.core.common

/**
 * 列表分页的纯计算。
 *
 * 记忆 / 画像两个页面共用同一套「第 x/y 页 · 共 n 条」口径，避免一个页面按 0 起始、
 * 另一个按 1 起始这类低级不一致。页码从 0 开始。
 */
object Paging {

    /**
     * 计算总页数。
     * @param total 总条数
     * @param pageSize 每页条数
     */
    fun pageCount(total: Int, pageSize: Int): Int {
        if (pageSize <= 0) return 1
        if (total <= 0) return 1
        return (total + pageSize - 1) / pageSize
    }

    /**
     * 把页码夹在合法范围。
     * @param page 页码
     * @param total 总条数
     * @param pageSize 每页条数
     */
    fun clampPage(page: Int, total: Int, pageSize: Int): Int =
        page.coerceIn(0, pageCount(total, pageSize) - 1)

    /**
     * 切出当前页切片。
     * @param items 条目列表
     * @param page 页码
     * @param pageSize 每页条数
     */
    fun <T> slice(items: List<T>, page: Int, pageSize: Int): List<T> {
        if (pageSize <= 0) return items
        val start = page.coerceAtLeast(0) * pageSize
        if (start >= items.size) return emptyList()
        return items.subList(start, minOf(start + pageSize, items.size))
    }

    /**
     * 生成标签。
     * @param page 页码
     * @param total 总条数
     * @param pageSize 每页条数
     */
    fun label(page: Int, total: Int, pageSize: Int): String =
        "第 ${page + 1}/${pageCount(total, pageSize)} 页 · 共 $total 条"
}
