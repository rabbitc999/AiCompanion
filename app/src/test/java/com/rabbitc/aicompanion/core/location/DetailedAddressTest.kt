package com.rabbitc.aicompanion.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 联网逆地理编码：解析 + URL 参数。不测网络，只测纯函数。 */
class DetailedAddressTest {

    private val sample = """
        {
          "display_name": "北京市朝阳区三里屯街道三里屯路19号, 朝阳区, 北京市, 中国",
          "address": {
            "house_number": "19",
            "road": "三里屯路",
            "neighbourhood": "三里屯",
            "suburb": "三里屯街道",
            "city_district": "朝阳区",
            "city": "北京市",
            "country": "中国",
            "postcode": "100027"
          }
        }
    """.trimIndent()

    @Test
    fun `parse extracts street level fields`() {
        val a = DetailedAddressParser.parse(sample)!!
        assertEquals("三里屯路", a.road)
        assertEquals("19", a.houseNumber)
        assertEquals("朝阳区", a.cityDistrict)
        assertEquals("北京市", a.city)
        assertTrue(a.displayName.startsWith("北京市朝阳区"))
    }

    @Test
    fun `describe is short and skips postcode and country`() {
        val text = DetailedAddressParser.parse(sample)!!.describe()
        assertTrue(text.contains("三里屯路"))
        assertTrue(text.contains("19"))
        assertFalse("不要把国家 / 邮编塞进 prompt", text.contains("中国"))
        assertFalse(text.contains("100027"))
    }

    @Test
    fun `parse returns null on missing display name or malformed json`() {
        assertNull(DetailedAddressParser.parse("""{"address":{}}"""))
        assertNull(DetailedAddressParser.parse("不是 json"))
    }

    @Test
    fun `describe falls back to display name when no address fields`() {
        val a = DetailedAddressParser.parse("""{"display_name":"某地附近"}""")!!
        assertEquals("某地附近", a.describe())
    }

    @Test
    fun `url sends precise coordinates and chinese`() {
        val url = DetailedAddressClient.url(39.937282, 116.454315)
        assertTrue(url.startsWith("https://nominatim.openstreetmap.org/reverse"))
        assertTrue(url.contains("lat=39.937282"))
        assertTrue(url.contains("lon=116.454315"))
        assertTrue(url.contains("accept-language=zh-CN"))
        assertTrue(url.contains("zoom=18"))
    }
}
