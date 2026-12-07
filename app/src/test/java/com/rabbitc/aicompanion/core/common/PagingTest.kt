package com.rabbitc.aicompanion.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

/** 记忆 / 画像分页的页码、切片与文案。 */
class PagingTest {

    @Test
    fun `page count rounds up and keeps one empty page`() {
        assertEquals(1, Paging.pageCount(0, 20))
        assertEquals(1, Paging.pageCount(20, 20))
        assertEquals(2, Paging.pageCount(21, 20))
        assertEquals(3, Paging.pageCount(60, 20))
    }

    @Test
    fun `slice returns the requested page`() {
        val items = (1..41).toList()
        assertEquals(20, Paging.slice(items, 0, 20).size)
        assertEquals(listOf(21, 22), Paging.slice(items, 1, 20).take(2))
        assertEquals(listOf(41), Paging.slice(items, 2, 20))
        assertEquals(emptyList<Int>(), Paging.slice(items, 9, 20))
    }

    @Test
    fun `clamp keeps the page inside the list`() {
        assertEquals(0, Paging.clampPage(-1, 41, 20))
        assertEquals(2, Paging.clampPage(9, 41, 20))
        assertEquals(0, Paging.clampPage(0, 0, 20))
    }

    @Test
    fun `label uses one-based pages and total count`() {
        assertEquals("第 2/3 页 · 共 41 条", Paging.label(1, 41, 20))
    }
}
