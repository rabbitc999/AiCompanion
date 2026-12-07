package com.rabbitc.aicompanion.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 离线最近邻与位置文案。 */
class OfflineGeocoderTest {

    private val beijing = Place("北京", "中国", 39.9042, 116.4074)
    private val shanghai = Place("上海", "中国", 31.2304, 121.4737)

    @Test
    fun `haversine is close to known distance`() {
        val km = OfflineGeocoder.haversine(beijing.lat, beijing.lon, shanghai.lat, shanghai.lon)
        assertTrue("北京到上海应约 1060km，实际 $km", km in 1000.0..1120.0)
    }

    @Test
    fun `nearest picks the closer city`() {
        val nearest = OfflineGeocoder.nearest(listOf(beijing, shanghai), 39.91, 116.40)
        assertEquals("北京", nearest?.first?.name)
        assertTrue(nearest!!.second < 5.0)
    }

    @Test
    fun `location prefers district over city`() {
        val location = UserLocation(
            city = "北京",
            cityRegion = "中国",
            district = "北京市朝阳区",
        )
        assertEquals("北京市朝阳区", location.describe())
    }

    @Test
    fun `parses the bundled row format`() {
        val places = OfflineGeocoder.parse(
            """[["北京","中国",39.9042,116.4074,21540000,"beijing peking"],["坏数据"]]""",
        )
        assertEquals(1, places.size)
        assertEquals("北京", places[0].name)
        assertEquals(39.9042, places[0].lat, 0.00001)
    }

    @Test
    fun `location falls back to city when district missing`() {
        val location = UserLocation(city = "东京", cityRegion = "日本")
        assertEquals("东京", location.describe())
    }
}
