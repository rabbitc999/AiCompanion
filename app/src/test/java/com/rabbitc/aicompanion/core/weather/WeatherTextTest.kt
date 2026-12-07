package com.rabbitc.aicompanion.core.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** WMO 天气码 / 风向 / 蒲福风级的中文换算。 */
class WeatherTextTest {

    @Test
    fun `wmo codes map to chinese descriptions`() {
        assertEquals("晴", WeatherText.describe(0))
        assertEquals("多云", WeatherText.describe(2))
        assertEquals("雾", WeatherText.describe(45))
        assertEquals("小雨", WeatherText.describe(61))
        assertEquals("雷阵雨", WeatherText.describe(95))
        assertEquals("未知天气", WeatherText.describe(999))
    }

    @Test
    fun `degrees map to eight wind directions`() {
        assertEquals("北风", WeatherText.direction(0))
        assertEquals("东北风", WeatherText.direction(45))
        assertEquals("东风", WeatherText.direction(90))
        assertEquals("南风", WeatherText.direction(200))
        assertEquals("北风", WeatherText.direction(350))
        assertNull(WeatherText.direction(null))
    }

    @Test
    fun `wind speed maps to beaufort levels`() {
        assertEquals(0, WeatherText.beaufort(0.2))
        assertEquals(1, WeatherText.beaufort(0.3))
        assertEquals(3, WeatherText.beaufort(5.4))
        assertEquals(4, WeatherText.beaufort(5.5))
        assertEquals(12, WeatherText.beaufort(32.7))
        assertNull(WeatherText.beaufort(null))
    }

    @Test
    fun `wind text combines direction and level`() {
        assertEquals("北风 3 级", WeatherText.wind(350, 4.2))
        assertEquals("风速 3 级", WeatherText.wind(null, 4.2))
        assertEquals("北风", WeatherText.wind(0, null))
        assertNull(WeatherText.wind(null, null))
    }

    @Test
    fun `temperature and range round to whole degrees`() {
        assertEquals("2°C", WeatherText.temperature(2.4))
        assertEquals("-5°C", WeatherText.temperature(-4.6))
        assertEquals("-4~5°C", WeatherText.range(-4.1, 5.2))
    }
}
