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
    // 插件源码真相源在项目根 plugins/；assets/plugins 是构建产物（release 下入口是字节码），
    // 单测校验的是入库源码的完整性，所以读真相源而不是 assets。工作目录为 app/ 模块。
    private val root = File("../plugins")
    private val expectedIds = setOf(
        "language-boost", "location-weather", "navigation-service",
        "table-view", "web-search",
        "gomoku", "xiangqi", "go", "rps", "dice", "daily-fortune", "idiom-chain",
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
    fun `chat more panel entries come from plugin manifests`() {
        // 面板名单的真相源是插件自己的 manifest：声明 ui[].point=chat_more 才出现。
        // 测试不维护一份插件 id 副本，增删入口只改插件清单；这里只校验声明本身合法。
        val declared = expectedIds.filter { id ->
            val manifest = PluginManifest.parse(File(File(root, id), "manifest.json").readText(Charsets.UTF_8))
            manifest.ui.any { it.point == "chat_more" }
        }.toSet()
        assertTrue("不能把所有系统插件都塞进面板", declared.isNotEmpty() && declared.size < expectedIds.size)
        // 面板每页 8 个：还有图片 / 拍照 / 文件 / 收藏 / 查找记录五个固定入口，别塞超过两页。
        assertTrue("面板入口过多", declared.size + 5 <= 16)

        // 每个声明都要有可见名称与插件包自带的 SVG 图标，不能引用宿主系统 drawable。
        declared.forEach { id ->
            val dir = File(root, id)
            val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
            val ext = manifest.ui.first { it.point == "chat_more" }
            assertTrue("$id 面板入口需要名称", ext.label.isNotBlank())
            assertTrue("$id 图标必须写在插件包内", ext.icon == "icon.svg")
            val icon = File(dir, ext.icon)
            assertTrue("$id 缺少自带图标 ${ext.icon}", icon.isFile)
            assertTrue("$id 图标必须是 SVG", icon.readText(Charsets.UTF_8).contains("<svg"))
        }
    }

    @Test
    fun `chat more launch params point at declared tools`() {
        // 启动参数走画布 / 直接执行：声明的 tool 必须是该插件真实导出的工具，
        // 否则点入口会 dispatch 到未知工具，用户看到空白页。
        // 遍历所有面板入口，不维护 id→tool 映射表；新增插件自动纳入校验。
        expectedIds.forEach { id ->
            val manifest = PluginManifest.parse(File(File(root, id), "manifest.json").readText(Charsets.UTF_8))
            val launch = manifest.ui.firstOrNull { it.point == "chat_more" }?.launch ?: return@forEach
            assertTrue("$id 启动工具不能为空", launch.tool.isNotBlank())
            assertTrue("$id 启动参数必须是合法 JSON", runCatching {
                kotlinx.serialization.json.Json.parseToJsonElement(launch.args)
            }.isSuccess)
            assertTrue("$id 启动工具必须已导出", launch.tool in manifest.tools)
        }

        // 每日运势点一下就出结果：direct=true，不经画布、不做选择。
        val fortune = PluginManifest.parse(File(File(root, "daily-fortune"), "manifest.json").readText(Charsets.UTF_8))
        val fortuneLaunch = fortune.ui.first { it.point == "chat_more" }.launch!!
        assertTrue("运势必须 direct 直出", fortuneLaunch.direct)
        assertTrue("运势工具必须已导出", fortuneLaunch.tool in fortune.tools)
    }

    @Test
    fun `location weather is both prompt and tool with no settings`() {
        val dir = File(root, "location-weather")
        val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
        assertEquals("location-weather", manifest.id)
        assertTrue("位置天气走提示词增强", manifest.isPrompt)
        assertTrue("位置天气也导出城市天气工具", manifest.isTool)
        assertTrue("必须声明 on_prompt 钩子", manifest.hasHook("on_prompt"))
        assertTrue("必须声明 on_timer 钩子刷新天气", manifest.hasHook("on_timer"))
        assertTrue("必须声明天气定时器", manifest.timers.any { it.id == "weather" })
        assertTrue("位置天气没有可调设置", manifest.settings.isEmpty())
        assertTrue("必须导出 city_weather", manifest.tools.contains("city_weather"))
        assertTrue(
            "必须声明所需权限",
            manifest.permissions.containsAll(
                listOf(
                    "location", "storage",
                    "network:geocoding-api.open-meteo.com",
                    "network:api.open-meteo.com",
                ),
            ),
        )
        assertTrue("插件页要能读说明", File(dir, manifest.readme).isFile)
        assertTrue("工具需要 SKILL", File(dir, manifest.skill).isFile)
        val lua = File(dir, "main.lua").readText(Charsets.UTF_8)
        assertTrue("on_prompt 必须读缓存", lua.contains("function on_prompt"))
        assertTrue("on_timer 必须读缓存", lua.contains("function on_timer"))
        assertTrue("必须有 spec()", lua.contains("function spec()"))
        assertTrue("必须有 handle()", lua.contains("function handle("))
        assertTrue("必须有离线城市数据", File(dir, "data/cities.json").isFile)
        assertTrue("必须有离线区县数据", File(dir, "data/districts.json").isFile)
        assertTrue("geo 模块必须解析 JSON", File(dir, "modules/geo.lua").readText(Charsets.UTF_8).contains("json.decode"))
        val toolLua = File(dir, "modules/city_weather.lua").readText(Charsets.UTF_8)
        assertTrue("工具必须通过宿主发起 HTTP", toolLua.contains("host_http"))
        assertTrue("天数必须限制在 1-7", toolLua.contains("days > 7"))
    }

    @Test
    fun `metro data covers sixteen cities with transfer stations`() {
        val cityFiles = mapOf(
            "beijing" to "北京", "shanghai" to "上海", "guangzhou" to "广州", "shenzhen" to "深圳",
            "nanjing" to "南京", "hefei" to "合肥", "tianjin" to "天津", "xuzhou" to "徐州",
            "chengdu" to "成都", "suzhou" to "苏州", "zhengzhou" to "郑州", "chongqing" to "重庆",
            "hangzhou" to "杭州", "wuhan" to "武汉", "xian" to "西安", "haerbin" to "哈尔滨",
        )
        cityFiles.forEach { (file, city) ->
            val data = File(root, "navigation-service/data/$file.json").readText(Charsets.UTF_8)
            val obj = Json.parseToJsonElement(data).jsonObject
            assertEquals(city, obj.getValue("city").toString().trim('"'))

            val lines = obj.getValue("lines").jsonObject
            val info = obj.getValue("info").jsonObject
            val dirs = obj.getValue("dirs").jsonObject
            val stations = obj.getValue("stations").jsonObject
            val transfers = obj.getValue("transfers").jsonObject
            val virtual = obj.getValue("virtual").jsonArray
            assertTrue("$city needs several lines", lines.isNotEmpty())
            // 每条线都要有可查询的元信息（metro_info 用），且刻意不含 link/image 外链字段。
            assertEquals("$city needs line info for every line", lines.size, info.size)
            info.values.forEach { node ->
                val meta = node.jsonObject
                assertTrue("$city line info needs formation", meta.containsKey("formation"))
                assertTrue("$city line info must not carry links", !meta.containsKey("link"))
            }
            // 哈尔滨只有 3 条线 / 6 个方向，是源数据里最小的网络；其余城市都 ≥8。
            val minDirs = if (city == "哈尔滨") 6 else 8
            assertTrue("$city needs direction keys", dirs.size >= minDirs)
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
    fun `guangzhou line 13 uses the real Yagang terminus`() {
        val data = File(root, "navigation-service/data/guangzhou.json").readText(Charsets.UTF_8)
        assertTrue("city data must not contain the obsolete 朝阳 terminus", !data.contains("朝阳"))
        assertTrue("guangzhou line 13 terminus must be 鸦岗", data.contains("鸦岗"))
        val obj = Json.parseToJsonElement(data).jsonObject
        val g13 = obj.getValue("dirs").jsonObject.keys.filter { it.startsWith("G13|") }
        assertTrue("G13 directions must exist", g13.isNotEmpty())
        g13.forEach { key ->
            assertTrue("G13 direction must end at 鸦岗: $key", key.contains("鸦岗"))
        }
        val info = obj.getValue("info").jsonObject.getValue("G13").jsonObject
        assertEquals("13号线", info.getValue("name").toString().trim('"'))
        assertEquals("8A", info.getValue("formation").toString().trim('"'))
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
    fun `navigation service exports route and metro tools after merge`() {
        val dir = File(root, "navigation-service")
        val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
        assertEquals("navigation-service", manifest.id)
        assertEquals("导航服务", manifest.name)
        assertEquals(setOf("amap_route", "metro_route", "metro_info"), manifest.tools.toSet())
        assertTrue("current_location must be removed", "current_location" !in manifest.tools)
        assertTrue("merge must drop cross-plugin module dependencies", manifest.moduleDependencies.isEmpty())
        assertTrue("merged plugin owns the twelve city datasets", File(dir, "data/guangzhou.json").isFile)
        val source = File(dir, "main.lua").readText(Charsets.UTF_8)
        assertTrue("old single-tool contract needs spec()", source.contains("function spec()"))
        assertTrue("old single-tool contract needs handle()", source.contains("function handle("))
        assertTrue("multi-tool plugin needs specs()", source.contains("function specs()"))
        assertTrue("multi-tool plugin needs handle_tool()", source.contains("function handle_tool("))
        assertTrue("tools must be dispatched by name", source.contains("name == 'amap_route'")
            && source.contains("name == 'metro_info'"))
        // amap / fallback 从跨插件依赖变成包内模块，地铁图算法也一并并进来。
        listOf("amap", "fallback", "common", "routing").forEach { name ->
            assertTrue("merged plugin needs modules/$name.lua", File(dir, "modules/$name.lua").isFile)
        }
        val skill = File(dir, manifest.skill).readText(Charsets.UTF_8)
        assertTrue("info query must stay link-free", skill.contains("不含网页链接"))
    }

    @Test
    fun `board plugins stay idle until a game is opened and can be stopped`() {
        // 棋盘插件靠自身 SVG 的 data-board-game 标记识别，宿主不维护插件 id 清单。
        // 新增棋盘插件只要按约定渲染标记 + 声明 ui.launch，就自动纳入这里校验。
        val boardPlugins = expectedIds.map { id -> File(root, id) }.filter { dir ->
            File(dir, "main.lua").readText(Charsets.UTF_8).contains("data-board-game=")
        }
        assertTrue("至少要有棋盘插件", boardPlugins.isNotEmpty())
        boardPlugins.forEach { dir ->
            val id = dir.name
            val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
            assertEquals(id, manifest.id)
            val lua = File(dir, "main.lua").readText(Charsets.UTF_8)

            // 宿主靠标记查插件：标记值必须等于插件 id，且入口配置由插件自己声明。
            assertTrue("$id 棋盘标记必须等于插件 id",
                lua.contains("data-board-game=\"$id\"") || lua.contains("data-board-game='$id'"))
            val ext = manifest.ui.firstOrNull { it.point == "chat_more" && it.launch != null }
            assertTrue("$id 棋盘必须声明 ui.launch", ext != null)
            assertTrue("$id 棋盘入口的 tool 必须已导出", ext!!.launch!!.tool in manifest.tools)

            assertTrue("$id needs prompt hooks while a game is active", manifest.isPrompt)
            assertTrue("$id must declare on_prompt", manifest.hasHook("on_prompt"))
            assertTrue("$id must declare on_outbound", manifest.hasHook("on_outbound"))
            assertTrue("$id needs session-isolated board storage", "storage" in manifest.permissions)

            val skill = File(dir, manifest.skill).readText(Charsets.UTF_8)
            assertTrue("$id SKILL must explain the silent idle state", skill.contains("默认静默"))
            assertTrue("$id SKILL must document how to stop", skill.contains("不玩了") && skill.contains("stop"))
            assertTrue("$id SKILL must state the board is visible to the model", skill.contains("对你可见"))

            assertTrue("$id must implement on_outbound", lua.contains("function on_outbound"))
            assertTrue("$id must implement on_prompt", lua.contains("function on_prompt"))
            assertTrue("$id must stay silent without a board", lua.contains("if not load_state() then return '' end"))
            assertTrue("$id must let text end the game", lua.contains("wants_stop(ctx.text)"))
            assertTrue("$id must nudge the model to open a game on explicit intent",
                lua.contains("function wants_start(text)") && lua.contains("inject_skill = true"))
            assertTrue("$id must clear the board on stop", lua.contains("action == 'stop'")
                && lua.contains("host_chat_set(STATE_KEY, '')"))
        }
    }

    @Test
    fun `rps plugin stays idle until the model explicitly starts a game`() {
        val dir = File(root, "rps")
        val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
        assertEquals("rps", manifest.id)
        assertTrue("rps must export rps_start to open a game", "rps_start" in manifest.tools)
        assertTrue("rps must export rps_play to settle a round", "rps_play" in manifest.tools)
        assertTrue("rps must export rps_stop to leave a game", "rps_stop" in manifest.tools)
        assertTrue("on_prompt is needed for state-aware hints", manifest.hasHook("on_prompt"))
        assertTrue("on_outbound is needed to hide the user move", manifest.hasHook("on_outbound"))
        assertTrue("session-isolated move needs storage", "storage" in manifest.permissions)

        val skill = File(dir, manifest.skill).readText(Charsets.UTF_8)
        assertTrue("SKILL must say the plugin is silent by default",
            skill.contains("默认") && skill.contains("静默"))
        assertTrue("SKILL must gate start on an explicit user request",
            skill.contains("rps_start") && skill.contains("用户明确"))

        val lua = File(dir, "main.lua").readText(Charsets.UTF_8)
        assertTrue("must implement on_outbound", lua.contains("function on_outbound"))
        assertTrue("outbound rewrite must be gated by await_user",
            lua.contains("state() ~= R.AWAIT_USER"))
        assertTrue("must expose start / play / stop tools", lua.contains("function specs()")
            && lua.contains("name = 'rps_start'") && lua.contains("name = 'rps_play'")
            && lua.contains("name = 'rps_stop'"))
        assertTrue("must let the user end a game in text", lua.contains("wants_stop(text)"))
        assertTrue("explicit intent must load SKILL and ask for rps_start",
            lua.contains("function wants_start(text)") && lua.contains("inject_skill = true")
                && lua.contains("请立即调用 rps_start"))
        assertTrue("models often write choice instead of ai; accept both",
            lua.contains("args.ai or args.choice") && skill.contains("choice"))
        assertTrue("game outcome must be a direct_reply so no blank second generation is needed",
            lua.contains("direct_reply = { text = resultText, svg = R.svg_result"))
        val rules = File(dir, "rps.lua").readText(Charsets.UTF_8)
        assertTrue("rps must render SVG gestures for choices and result",
            rules.contains("function M.svg_choices()") && rules.contains("function M.svg_result(")
                && rules.contains("<svg"))
        assertTrue("move must live in session-isolated storage",
            lua.contains("host_chat_get") && lua.contains("host_chat_set"))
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

    @Test
    fun `dice plugin rolls with session-isolated history`() {
        val dir = File(root, "dice")
        val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
        assertEquals("dice", manifest.id)
        assertTrue("dice must export roll_dice", "roll_dice" in manifest.tools)
        assertTrue("dice needs storage for session-isolated history", "storage" in manifest.permissions)
        assertTrue(File(dir, manifest.skill).isFile)
        assertTrue(File(dir, manifest.readme).isFile)
        val lua = File(dir, "main.lua").readText(Charsets.UTF_8)
        assertTrue("must use specs()", lua.contains("function specs()"))
        assertTrue("must keep history per session",
            lua.contains("host_chat_set(k, v)") && lua.contains("chat_set(K_HISTORY"))
        assertTrue("must render dice svg via direct_reply", lua.contains("direct_reply = { text = text, svg = svg }"))
        assertTrue("must reject invalid notation", lua.contains("看不懂这个骰式"))
    }

    @Test
    fun `daily fortune plugin is one draw per day keyed by date`() {
        val dir = File(root, "daily-fortune")
        val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
        assertEquals("daily-fortune", manifest.id)
        assertTrue("daily-fortune must export daily_fortune", "daily_fortune" in manifest.tools)
        assertTrue("needs storage for daily cache", "storage" in manifest.permissions)
        assertTrue("ships tarot deck", File(dir, "data/tarot.json").isFile)
        assertTrue(File(dir, manifest.skill).isFile)
        assertTrue(File(dir, manifest.readme).isFile)
        val lua = File(dir, "main.lua").readText(Charsets.UTF_8)
        assertTrue("must seed by date", lua.contains("seed_for(date, theme)") && lua.contains("host_today"))
        assertTrue("must cache per session",
            lua.contains("host_chat_set(k, v)") && lua.contains("chat_set(K_CACHE"))
        assertTrue("must mark cached draws", lua.contains("cached = cached"))
        assertTrue("must render svg", lua.contains("direct_reply = { text = text, svg = render_svg(res) }"))
    }

    @Test
    fun `idiom chain plugin reuses the guessing-game state machine`() {
        val dir = File(root, "idiom-chain")
        val manifest = PluginManifest.parse(File(dir, "manifest.json").readText(Charsets.UTF_8))
        assertEquals("idiom-chain", manifest.id)
        assertTrue("idiom must export start/play/stop",
            listOf("idiom_start", "idiom_play", "idiom_stop").all { it in manifest.tools })
        assertTrue("needs prompt hooks for state-aware hints", manifest.hasHook("on_prompt"))
        assertTrue("needs outbound to capture the user idiom", manifest.hasHook("on_outbound"))
        assertTrue("needs session-isolated chain storage", "storage" in manifest.permissions)
        assertTrue("ships idiom deck", File(dir, "data/idioms.json").isFile)
        assertTrue(File(dir, manifest.skill).isFile)
        assertTrue(File(dir, manifest.readme).isFile)
        val lua = File(dir, "main.lua").readText(Charsets.UTF_8)
        assertTrue("must use the shared rules module", lua.contains("require('chain')"))
        assertTrue("must expose state-aware hooks", lua.contains("function on_outbound") && lua.contains("function on_prompt"))
        assertTrue("must gate start on explicit intent", lua.contains("function wants_start(text)") && lua.contains("idiom_start"))
        assertTrue("must let text end the game", lua.contains("wants_stop(text)"))
        assertTrue("answers must be a direct_reply", lua.contains("direct_reply = { text = text, svg = svg }"))
        val deck = File(dir, "data/idioms.json").readText(Charsets.UTF_8)
        assertTrue("deck must be non-trivial", deck.length > 1000)
        assertTrue("deck must not contain the typo", !deck.contains("生龙虎\""))
    }

    companion object {
        val KNOWN_TYPES = setOf(
            "string", "text", "int", "number", "bool", "secret",
            "image", "date", "dateTime", "time", "choice", "enum",
        )
    }
}
