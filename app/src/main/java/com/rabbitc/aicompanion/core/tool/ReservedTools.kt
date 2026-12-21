package com.rabbitc.aicompanion.core.tool

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * 预留工具的**声明清单**。
 *
 * 这里只描述「将来 AI 可能要调用什么」，不写任何实现，也全部默认 disabled：
 * - 现在的聊天请求不会因为这些声明多出一个字节；
 * - 将来要做某个能力时，把对应 [ToolSpec.enabled] 打开并给 [ToolRegistry.register] 传真正的
 *   [ToolHandler]，链路（声明 / 解析 / 分发 / 结果回填）就都现成了。
 *
 * 和位置相关的几个工具（[REVERSE_GEOCODE] / [NEARBY_TRANSIT]）对应需求
 * 「让 AI 知道具体位置、能查公交地铁」——但真正的位置能力在 `core.location`，
 * 这边只是先把调用口留好，不重复实现。
 */
object ReservedTools {

    /** 坐标 → 详细地址。和 core.location 的逆地理编码对应。 */
    val REVERSE_GEOCODE = spec(
        name = "reverse_geocode",
        description = "把经纬度转换成详细地址。仅在用户明确开启位置共享后可用。",
        properties = buildJsonObject {
            putJsonObject("latitude") { put("type", "number"); put("description", "纬度") }
            putJsonObject("longitude") { put("type", "number"); put("description", "经度") }
        },
        required = listOf("latitude", "longitude"),
    )

    /** 附近的公交 / 地铁站与线路。 */
    val NEARBY_TRANSIT = spec(
        name = "nearby_transit",
        description = "查询指定地址附近的公交站、地铁站和经过线路。",
        properties = buildJsonObject {
            putJsonObject("address") { put("type", "string"); put("description", "详细地址或坐标") }
            putJsonObject("radius_m") { put("type", "integer"); put("description", "搜索半径，米") }
        },
        required = listOf("address"),
    )

    /** 公交换乘路线。 */
    val TRANSIT_ROUTE = spec(
        name = "transit_route",
        description = "查询从出发地到目的地的公交 / 地铁路线。",
        properties = buildJsonObject {
            putJsonObject("from") { put("type", "string") }
            putJsonObject("to") { put("type", "string") }
        },
        required = listOf("from", "to"),
    )

    /** 把全部预留工具注册进注册表——全是 disabled + 未实现，注册本身不会声明任何能力。 */
    fun registerAll(registry: ToolRegistry) {
        listOf(REVERSE_GEOCODE, NEARBY_TRANSIT, TRANSIT_ROUTE).forEach {
            registry.register(it, UnimplementedHandler)
        }
    }

    /** 生成规格。 */
    private fun spec(
        name: String,
        description: String,
        properties: JsonObject,
        required: List<String>,
    ) = ToolSpec(
        name = name,
        description = description,
        parameters = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                properties.entries.forEach { (k, v) -> put(k, v) }
            }
            put(
                "required",
                kotlinx.serialization.json.JsonArray(
                    required.map { kotlinx.serialization.json.JsonPrimitive(it) },
                ),
            )
        },
        enabled = false,
    )
}
