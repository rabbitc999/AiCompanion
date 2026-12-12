package com.rabbitc.aicompanion.core.plugin

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 内置插件包完整性：manifest 能解析、声明的文件存在、设置类型合法。
 *
 * 这些校验放在 JVM 单测里，避免打包时才发现某个插件缺文件而静默加载失败。
 */
class BuiltinPluginsTest {
    private val root = File("src/main/assets/plugins")
    private val expectedIds = setOf(
        "city-weather", "language-boost", "location-weather", "metro-planner",
        "navigation-service", "table-view", "web-search",
    )

    @Test
    fun `plugin cap is raised to 512`() {
        assertEquals(512, PluginManager.MAX_PLUGINS)
        assertTrue("builtin plugins must all fit under the cap", expectedIds.size < PluginManager.MAX_PLUGINS)
    }

    @Test
    fun `system plugins cannot be uninstalled`() {
        // 守卫是纯函数：内置 id 一律拒绝，用户插件放行，空集合不误伤。
        assertFalse("builtin id must be rejected",
            PluginManager.uninstallAllowed(expectedIds.first(), expectedIds))
        assertTrue("user plugin must be allowed",
            PluginManager.uninstallAllowed("my_custom_plugin", expectedIds))
        assertTrue("nothing is builtin when the set is empty",
            PluginManager.uninstallAllowed("my_custom_plugin", emptySet()))
        // 全部系统插件一个都不能漏。
        expectedIds.forEach { id ->
            assertFalse("$id is a system plugin and must not be uninstallable",
                PluginManager.uninstallAllowed(id, expectedIds))
        }
    }

    @Test
    fun `only builtin plugins in expected set remain`() {
        val ids = root.listFiles { it.isDirectory }?.map { it.name }?.toSet().orEmpty()
        assertEquals(expectedIds, ids)
        assertFalse(File(root, "hello").exists())
        assertFalse(File(root, "tsundere").exists())
    }

    @Test
    fun `every manifest parses and declares existing files`() {
        expectedIds.forEach { id ->
            val dir = File(root, id)
            val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
            assertEquals(id, manifest.id)
            assertTrue("$id needs author", manifest.author.isNotBlank())
            assertTrue("$id needs authorId", manifest.authorId.isNotBlank())
            assertTrue(File(dir, manifest.entry).isFile)
            if (manifest.skill.isNotBlank()) assertTrue(File(dir, manifest.skill).isFile)
            if (manifest.readme.isNotBlank()) assertTrue(File(dir, manifest.readme).isFile)
            manifest.moduleDependencies.forEach { dep ->
                dep.modules.forEach { rel ->
                    assertTrue("$id depends on missing module ${dep.plugin}/$rel", File(File(root, dep.plugin), rel).isFile)
                }
            }
            manifest.flattenSettings().forEach { def ->
                assertTrue("unknown setting type ${def.type} in $id", def.type in KNOWN_TYPES)
                if (def.type == "choice") {
                    assertTrue("choice needs options in $id", def.options.isNotEmpty())
                    // "显示|值" 映射不允许出现空的显示文本或空值。
                    def.options.forEach { option ->
                        val parts = option.split('|', limit = 2)
                        assertTrue("bad choice option '$option' in $id",
                            parts.all { it.isNotBlank() } && parts.size <= 2)
                    }
                }
            }
        }
    }

    @Test
    fun `city weather is a network tool with bounded forecast days`() {
        val dir = File(root, "city-weather")
        val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
        assertEquals("city-weather", manifest.id)
        assertTrue("城市天气必须是工具插件", manifest.isTool)
        assertFalse("城市天气不靠提示词注入", manifest.isPrompt)
        assertTrue("必须导出 city_weather", manifest.tools.contains("city_weather"))
        assertTrue(
            "必须声明 Open-Meteo 的两个域名",
            manifest.permissions.containsAll(
                listOf(
                    "network:geocoding-api.open-meteo.com",
                    "network:api.open-meteo.com",
                ),
            ),
        )
        assertTrue("插件页要能读说明", File(dir, manifest.readme).isFile)
        assertTrue("工具需要 SKILL", File(dir, manifest.skill).isFile)
        val lua = File(dir, "main.lua").readText(Charsets.UTF_8)
        assertTrue("必须通过宿主发起 HTTP", lua.contains("host_http"))
        assertTrue("必须有 spec()", lua.contains("function spec()"))
        assertTrue("必须有 handle()", lua.contains("function handle("))
        assertTrue("天数必须限制在 1-7", lua.contains("days > 7"))
    }

    @Test
    fun `location weather is a prompt-only plugin with no settings`() {
        val manifest = PluginManifest.parse(File(root, "location-weather/manifest.json").readText(Charsets.UTF_8))
        assertTrue("位置天气必须走提示词增强", manifest.isPrompt)
        assertFalse("位置天气不是工具插件", manifest.isTool)
        assertTrue("必须声明 on_prompt 钩子", manifest.hasHook("on_prompt"))
        assertTrue("位置天气没有可调设置", manifest.settings.isEmpty())
        assertTrue("提示词插件不声明工具", manifest.tools.isEmpty())
        assertTrue("需要 location 权限读位置与天气缓存", "location" in manifest.permissions)
        val lua = File(root, "location-weather/main.lua").readText(Charsets.UTF_8)
        assertTrue("on_prompt 必须读位置", lua.contains("host_location()"))
        assertTrue("on_prompt 必须读天气", lua.contains("host_weather()"))
    }

    @Test
    fun `metro data covers twelve cities with transfer stations`() {
        val cityFiles = mapOf(
            "beijing" to "北京", "shanghai" to "上海", "guangzhou" to "广州", "shenzhen" to "深圳",
            "nanjing" to "南京", "hefei" to "合肥", "tianjin" to "天津", "xuzhou" to "徐州",
            "chengdu" to "成都", "suzhou" to "苏州", "zhengzhou" to "郑州", "chongqing" to "重庆",
        )
        cityFiles.forEach { (file, city) ->
            val data = File(root, "metro-planner/data/$file.json").readText(Charsets.UTF_8)
            val obj = Json.parseToJsonElement(data).jsonObject
            assertEquals(city, obj.getValue("city").toString().trim('"'))

            val lines = obj.getValue("lines").jsonObject
            val dirs = obj.getValue("dirs").jsonObject
            val stations = obj.getValue("stations").jsonObject
            val transfers = obj.getValue("transfers").jsonObject
            val virtual = obj.getValue("virtual").jsonArray
            assertTrue("$city needs several lines", lines.isNotEmpty())
            assertTrue("$city needs direction keys", dirs.size >= 8)
            assertTrue("$city needs station coordinates", stations.size > 20)
            assertTrue("$city needs transfer stations", transfers.isNotEmpty() || virtual.isNotEmpty())

            // 方向键图里的每站至少含 [站名, 里程, 停站, 预计算运行秒数, 状态]。
            val firstDir = dirs.values.first().jsonObject
            val firstStation = firstDir.getValue("stations").jsonArray.first().jsonArray
            assertTrue("$city needs precomputed run time", firstStation.size >= 5)

            // 站点坐标凸包：城市自动识别靠它判断 GPS 落点，顶点须是 [lon, lat] 且在中国境内。
            val hull = obj.getValue("hull").jsonArray
            assertTrue("$city needs a coordinate hull", hull.size >= 3)
            hull.forEach { vertex ->
                val pair = vertex.jsonArray
                assertEquals("$city hull vertex must be [lon, lat]", 2, pair.size)
                val lon = pair[0].toString().toDouble()
                val lat = pair[1].toString().toDouble()
                assertTrue("$city hull lon out of range", lon in 73.0..135.0)
                assertTrue("$city hull lat out of range", lat in 18.0..54.0)
            }
        }
    }

    @Test
    fun `fallback geocoder exists`() {
        assertTrue(File(root, "navigation-service/modules/fallback.lua").isFile)
    }

    @Test
    fun `table plugin ships skill and readme for its tool`() {
        val id = "table-view"
        val tool = "table_show"
        val dir = File(root, id)
        val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
        assertEquals(id, manifest.id)
        assertTrue("$id registers $tool", tool in manifest.tools)
        assertTrue("$id needs SKILL.md", File(dir, manifest.skill).isFile)
        assertTrue("$id needs README.md", File(dir, manifest.readme).isFile)
        val skillText = File(dir, manifest.skill).readText(Charsets.UTF_8)
        assertTrue("$id skill must document the tool", skillText.contains(tool))
        val source = File(dir, "main.lua").readText(Charsets.UTF_8)
        assertTrue("$id main must use direct_reply", source.contains("direct_reply"))
    }

    @Test
    fun `navigation service exports only the route tool`() {
        val dir = File(root, "navigation-service")
        val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
        assertEquals("navigation-service", manifest.id)
        assertTrue("amap_route" in manifest.tools)
        assertTrue("current_location must be removed", "current_location" !in manifest.tools)
        val source = File(dir, "main.lua").readText(Charsets.UTF_8)
        assertTrue("single-tool plugin needs spec()", source.contains("function spec()"))
        assertTrue("single-tool plugin needs handle()", source.contains("function handle("))
        // amap.lua / fallback.lua 仍供 metro-planner 跨插件复用，必须保留。
        assertTrue(File(dir, "modules/amap.lua").isFile)
        assertTrue(File(dir, "modules/fallback.lua").isFile)

        val metro = PluginManifest.parse(File(root, "metro-planner/manifest.json").readText(Charsets.UTF_8))
        assertTrue(metro.moduleDependencies.any { it.plugin == "navigation-service" })
    }

    @Test
    fun `web search plugin is a thin bridge behind a system-only host capability`() {
        val dir = File(root, "web-search")
        val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
        assertEquals("web-search", manifest.id)
        assertTrue("web-search registers web_search", "web_search" in manifest.tools)
        assertTrue("must declare the system-only capability", "system:web_search" in manifest.permissions)
        assertTrue("must not bypass host with raw network permission",
            manifest.permissions.none { it.startsWith("network:") })
        assertTrue(File(dir, manifest.skill).isFile)
        assertTrue(File(dir, manifest.readme).isFile)

        val lua = File(dir, "main.lua").readText(Charsets.UTF_8)
        assertTrue("must call host_web_search", lua.contains("host_web_search"))
        assertTrue("must not do HTTP itself", !lua.contains("host_http"))
        assertTrue("must not claim direct reply", !lua.contains("direct_reply"))
    }

    companion object {
        val KNOWN_TYPES = setOf(
            "string", "text", "int", "number", "bool", "secret",
            "image", "date", "dateTime", "time", "choice", "enum",
        )
    }
}
