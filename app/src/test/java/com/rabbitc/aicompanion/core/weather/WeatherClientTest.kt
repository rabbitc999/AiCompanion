package com.rabbitc.aicompanion.core.weather

import org.junit.Assert.assertTrue
import org.junit.Test

/** Open-Meteo 请求参数：城市级坐标、3 天、m/s、自动时区。 */
class WeatherClientTest {

    @Test
    fun `url carries city coordinates and three day forecast`() {
        val url = WeatherClient.url(39.9042, 116.4074)
        assertTrue(url.startsWith("https://api.open-meteo.com/v1/forecast?"))
        assertTrue(url.contains("latitude=39.9042"))
        assertTrue(url.contains("longitude=116.4074"))
        assertTrue(url.contains("forecast_days=3"))
        assertTrue(url.contains("timezone=auto"))
        assertTrue("风速必须用 m/s，客户端自己换算风级", url.contains("wind_speed_unit=ms"))
        assertTrue(url.contains("weather_code"))
    }
}
