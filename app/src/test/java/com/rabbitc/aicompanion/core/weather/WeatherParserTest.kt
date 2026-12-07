package com.rabbitc.aicompanion.core.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Open-Meteo JSON → WeatherSnapshot：缺字段降级、不该导致的整条丢弃。 */
class WeatherParserTest {

    private val fetchedAt = 1_796_636_700_000L // 2026-12-07 17:45 Asia/Shanghai 附近，具体值不影响结构断言

    private val full = """
        {
          "latitude": 39.9042,
          "longitude": 116.4074,
          "timezone": "Asia/Shanghai",
          "current": {
            "time": "2026-12-07T17:45",
            "temperature_2m": 2.4,
            "relative_humidity_2m": 35,
            "apparent_temperature": 0.6,
            "precipitation": 0.0,
            "weather_code": 0,
            "wind_speed_10m": 4.2,
            "wind_direction_10m": 350
          },
          "daily": {
            "time": ["2026-12-07", "2026-12-08", "2026-12-09"],
            "weather_code": [0, 3, 61],
            "temperature_2m_max": [5.2, 6.4, 7.1],
            "temperature_2m_min": [-4.1, -3.2, 1.0],
            "precipitation_probability_max": [10, 20, 70]
          }
        }
    """.trimIndent()

    @Test
    fun `parses current weather and three day forecast`() {
        val snapshot = WeatherParser.parse(full, "北京", fetchedAt)!!
        assertEquals("北京", snapshot.city)
        assertEquals("Asia/Shanghai", snapshot.zoneId)
        assertEquals(2.4, snapshot.now.temperature, 0.001)
        assertEquals(35, snapshot.now.humidity)
        assertEquals(350, snapshot.now.windDirection)
        assertEquals(3, snapshot.days.size)
        assertEquals("2026-12-09", snapshot.days[2].date.toString())
        assertEquals(70, snapshot.days[2].precipitationProbability)
    }

    @Test
    fun `missing optional fields degrade instead of failing`() {
        val raw = """
            {
              "timezone": "Asia/Shanghai",
              "current": {"temperature_2m": 3, "weather_code": 3},
              "daily": {
                "time": ["2026-12-07"],
                "weather_code": [3],
                "temperature_2m_max": [6],
                "temperature_2m_min": [-1],
                "precipitation_probability_max": [null]
              }
            }
        """.trimIndent()
        val snapshot = WeatherParser.parse(raw, "北京", fetchedAt)!!
        assertNull(snapshot.now.humidity)
        assertNull(snapshot.now.windSpeed)
        assertEquals(1, snapshot.days.size)
        assertNull(snapshot.days[0].precipitationProbability)
    }

    @Test
    fun `missing current temperature fails closed`() {
        val raw = """{"current":{"weather_code":0}}"""
        assertNull(WeatherParser.parse(raw, "北京", fetchedAt))
    }

    @Test
    fun `garbage json does not crash`() {
        assertNull(WeatherParser.parse("not json", "北京", fetchedAt))
        assertNull(WeatherParser.parse("[]", "北京", fetchedAt))
    }

    @Test
    fun `unknown timezone falls back later in prompt render`() {
        val raw = full.replace("Asia/Shanghai", "Not/AZone")
        val snapshot = WeatherParser.parse(raw, "北京", fetchedAt)!!
        assertTrue(snapshot.zoneId == "Not/AZone")
    }
}
