package com.rabbitc.aicompanion.core.weather

import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** 天气块渲染 + 只进动态区 + 没数据时的「不知道」兜底。 */
class WeatherPromptTest {

    private val fetchedAt = ZonedDateTime.of(
        2026, 12, 7, 17, 45, 0, 0, ZoneId.of("Asia/Shanghai"),
    ).toInstant().toEpochMilli()

    private fun snapshot(zone: String = "Asia/Shanghai") = WeatherSnapshot(
        city = "北京",
        fetchedAt = fetchedAt,
        zoneId = zone,
        now = WeatherNow(
            code = 0,
            temperature = 2.4,
            apparent = 0.6,
            humidity = 35,
            windSpeed = 4.2,
            windDirection = 350,
        ),
        days = listOf(
            WeatherDay(LocalDate.of(2026, 12, 7), 0, 5.2, -4.1, 10),
            WeatherDay(LocalDate.of(2026, 12, 8), 3, 6.4, -3.2, 20),
            WeatherDay(LocalDate.of(2026, 12, 9), 61, 7.1, 1.0, 70),
        ),
    )

    private fun companion() = CompanionEntity(
        id = 1,
        name = "小雪",
        personalityJson = RelationCodec.write(
            "{}",
            RelationProfile(RelationKind.BESTIE, 50, "她是我的老朋友", "FEMALE", "MALE"),
        ),
    )

    @Test
    fun `renders current weather and three day forecast in chinese`() {
        val text = WeatherPrompt.render(snapshot())
        assertTrue(text.startsWith("【天气】北京（数据获取于 2026-12-07 17:45"))
        assertTrue(text.contains("现在：晴，2°C，体感 1°C，湿度 35%，北风 3 级"))
        assertTrue(text.contains("今天 12-07：晴，-4~5°C，降水概率 10%"))
        assertTrue(text.contains("明天 12-08：阴，-3~6°C，降水概率 20%"))
        assertTrue(text.contains("后天 12-09：小雨，1~7°C，降水概率 70%"))
        assertTrue(text.contains("本块没写的日期 / 城市就直说不知道"))
        assertTrue("不主动报概率数字，除非用户问", text.contains("不要主动报出百分比数字"))
    }

    @Test
    fun `invalid zone falls back without crashing`() {
        val text = WeatherPrompt.render(snapshot(zone = "Not/AZone"))
        assertTrue(text.contains("今天 12-07"))
    }

    @Test
    fun `unknown block explicitly tells the model not to guess`() {
        val text = WeatherPrompt.unknown()
        assertTrue(text.contains("没有取到实时天气"))
        assertTrue(text.contains("直说不知道"))
        assertTrue(text.contains("不要凭印象编"))
    }

    @Test
    fun `weather block stays out of stable prompt and enters volatile context`() {
        val block = WeatherPrompt.render(snapshot())
        val stable = PromptAssembler.buildStableSystemPrompt(companion())
        assertFalse("天气不进稳定 system，避免打穿缓存前缀", stable.contains("【天气】"))

        val without = PromptAssembler.buildVolatileContext(companion(), emptyList(), emptyList())
        assertFalse(without.contains("【天气】"))

        val withWeather = PromptAssembler.buildVolatileContext(
            companion(), emptyList(), emptyList(), weatherContext = block,
        )
        assertTrue(withWeather.contains(block.trim()))
    }

    @Test
    fun `dsh plan keeps weather in the dynamic message only`() {
        val block = WeatherPrompt.render(snapshot())
        val plan = DshContext.assemble(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
            relationLocked = false,
            weatherContext = block,
            history = emptyList(),
            current = null,
        )
        assertFalse(plan.system.contains("【天气】"))
        assertTrue(plan.messages.any { it.content.contains("【天气】") })
    }
}
