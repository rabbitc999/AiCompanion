package com.rabbitc.aicompanion.core.group

import com.rabbitc.aicompanion.core.ai.AiEndpointConfig

/**
 * 群聊离线联调用的假模型（**只在 debug 包存在**）。
 *
 * 服务配置里把 baseUrl 填 `mock://group` 即可不联网把整条链路跑通：群聊编排 → 流式播字 → 落库 → 列表/气泡。
 * 回答格式与真实要求完全一致（`{"speak":true,"text":...,"next":...}`）。
 */
class GroupMockGenerator(
    private val chunkDelayMs: Long = 30L,
) : GroupGenerator {

    override suspend fun generate(turn: GroupTurn, onDelta: (String) -> Unit, onReasoning: () -> Unit): String {
        val raw = compose(turn)
        var i = 0
        while (i < raw.length) {
            val next = minOf(i + 4, raw.length)
            onDelta(raw.substring(i, next))
            i = next
            kotlinx.coroutines.delay(chunkDelayMs)
        }
        return raw
    }

    private fun compose(turn: GroupTurn): String {
        val system = turn.messages.firstOrNull()?.content.orEmpty()
        val name = turn.speaker.name
        // 用「轮数」当种子：同一轮里每个人说的话都不一样，下一轮又会整体换一批
        val round = turn.messages.size % 7
        fun pick(options: List<String>): String = options[(round * 3 + name.length) % options.size]

        val opinions = listOf(
            "宅家才是最省钱的选项",
            "出门一次比躺一天值得",
            "先看看天气预报再定",
            "人挤人的场合我一概不去",
            "预算先定下来，别聊虚的",
            "路线谁来定？没人定就散了吧",
            "我更在意和谁去，去哪无所谓",
        )
        val openers = listOf("说真的，", "我不这么看：", "行吧，", "你们别争了，", "我先抛个砖——")
        val body = when {
            system.contains("（在群里，主持人）") && round % 4 == 0 ->
                "先把话接住：${pick(opinions)}。后面想说的排个队，别插嘴。"
            system.contains("（在群里，潜水）") && round % 3 != 0 -> "……（默默点头）"
            else -> "${pick(openers)}${pick(opinions)}。"
        }
        val safe = body.replace("\\", "").replace("\"", "'")
        // 偶尔抢一下话：让编排里的 next 分支也被跑到
        val nextName = if (round % 5 == 0) nextCompanionName(system) else ""
        return """{"speak": true, "text": "$safe", "next": "$nextName"}"""
    }

    /** 群档案里「群成员」那段的第一个名字，用来模拟模型指定下一位。 */
    private fun nextCompanionName(system: String): String {
        val block = system.substringAfter("群成员：", "")
        val line = block.lines().firstOrNull { it.trim().startsWith("- ") } ?: return ""
        return line.trim().removePrefix("- ").substringBefore("（").trim()
    }

    companion object {
        const val BASE_URL = "mock://group"

        /** 服务配置指向 mock://group 时，不请求网络，直接用 [GroupMockGenerator]。 */
        fun isMock(endpoint: AiEndpointConfig): Boolean = endpoint.baseUrl.trim().startsWith("mock://")
    }
}
