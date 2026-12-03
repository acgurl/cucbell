package com.acgurl.cucbell.parsing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** SKZC 位串展开与列表分隔（引擎 util.js parseWeekBits/splitList 同构语义）。 */
class WeekBitsTest {

    @Test
    fun `empty and invalid inputs return null`() {
        assertNull(parseWeekBits(null))
        assertNull(parseWeekBits(""))
        assertNull(parseWeekBits("01a2"))
        assertNull(parseWeekBits("２１"))
    }

    @Test
    fun `single week`() {
        assertEquals(listOf(1), parseWeekBits("1"))
        assertEquals(listOf(2), parseWeekBits("01"))
    }

    @Test
    fun `all weeks set`() {
        assertEquals(listOf(1, 2, 3, 4), parseWeekBits("1111"))
    }

    @Test
    fun `odd weeks (单周)`() {
        assertEquals(listOf(1, 3, 5, 7), parseWeekBits("10101010"))
    }

    @Test
    fun `even weeks (双周)`() {
        assertEquals(listOf(2, 4, 6, 8), parseWeekBits("01010101"))
    }

    @Test
    fun `splitList handles chinese and english separators`() {
        assertEquals(listOf("武艳辉", "邬丽云"), splitList("武艳辉,邬丽云"))
        assertEquals(listOf("a", "b", "c", "d"), splitList("a,b，c、d"))
        assertEquals(emptyList<String>(), splitList(null))
        assertEquals(emptyList<String>(), splitList(" , , "))
    }

    @Test
    fun `nullIfBlank matches JS falsy-to-null semantics`() {
        assertNull(nullIfBlank(null))
        assertNull(nullIfBlank(""))
        assertEquals("x", nullIfBlank("x"))
    }
}
