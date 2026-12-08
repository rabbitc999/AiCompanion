package com.rabbitc.aicompanion.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

/** 通讯录字母分组：中文用 GB2312 拼音序，英文取首字母，其它进 #。 */
class PinyinIndexTest {

    @Test
    fun chineseNames_usePinyinInitial() {
        assertEquals("A", PinyinIndex.section("阿狸"))
        assertEquals("C", PinyinIndex.section("陈默"))
        assertEquals("L", PinyinIndex.section("李清照"))
        assertEquals("W", PinyinIndex.section("王五"))
        assertEquals("X", PinyinIndex.section("小满"))
        assertEquals("Z", PinyinIndex.section("张三"))
    }

    @Test
    fun latinAndSymbols() {
        assertEquals("T", PinyinIndex.section("tina"))
        assertEquals("A", PinyinIndex.section("Alice"))
        assertEquals(PinyinIndex.OTHER, PinyinIndex.section("123 小满"))
        assertEquals(PinyinIndex.OTHER, PinyinIndex.section(""))
    }

    @Test
    fun sortedNames_groupByLetterAndOtherLast() {
        val names = listOf("张三", "小满", "Alice", "陈默", "123", "王五")
        assertEquals(
            listOf("Alice", "陈默", "王五", "小满", "张三", "123"),
            names.sortedWith(PinyinIndex.comparator()),
        )
    }

    @Test
    fun indexBar_hasAzAndHash() {
        assertEquals(27, PinyinIndex.letters.size)
        assertEquals("A", PinyinIndex.letters.first())
        assertEquals(PinyinIndex.OTHER, PinyinIndex.letters.last())
    }
}
