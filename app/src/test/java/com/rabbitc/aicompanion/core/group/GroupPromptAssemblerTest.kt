package com.rabbitc.aicompanion.core.group

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 群聊 Prompt 组装：群档案注入 + 历史映射 + user/assistant 配平。 */
class GroupPromptAssemblerTest {

    private val members = listOf(
        GroupMemberEntity(id = 1, conversationId = 7, companionId = 1, role = GroupRole.HOST, stance = "我负责控场，谁跑题我拉回来", sortOrder = 0),
        GroupMemberEntity(id = 2, conversationId = 7, companionId = 2, role = GroupRole.MEMBER, stance = "我负责挑刺，不轻易同意别人", sortOrder = 1),
        GroupMemberEntity(id = 3, conversationId = 7, companionId = 3, role = GroupRole.LURKER, stance = "我话少，但一开口就扎心", sortOrder = 2),
        GroupMemberEntity(id = 4, conversationId = 7, companionId = 4, role = GroupRole.READONLY, stance = "挂名", sortOrder = 3),
    )
    private val names = mapOf(1L to "主持", 2L to "挑刺", 3L to "潜水员", 4L to "挂名")
    private val profile = GroupPromptAssembler.GroupProfile(
        title = "周末聊什么",
        topic = "要不要一起去露营",
        members = members,
        names = names,
    )

    private fun me() = CompanionEntity(id = 2, name = "挑刺", personalityJson = """{"styles":["毒舌"]}""")

    @Test
    fun `system prompt carries group profile and rules`() {
        val prompt = GroupPromptAssembler.buildSystemPrompt(me(), members, names, profile)
        assertTrue(prompt.contains("你只代表你自己"))
        assertTrue(prompt.contains("群名：周末聊什么"))
        assertTrue(prompt.contains("群话题：要不要一起去露营"))
        assertTrue(prompt.contains("负责挑刺"))
        assertTrue(prompt.contains("禁止出现 @ 符号"))
        assertTrue(prompt.contains("\"speak\": true"))
        // 不黏人：公开版人格必须写明
        assertTrue(prompt.contains("公开版"))
        // 我的立场卡注入
        assertTrue(prompt.contains("你在群里的立场"))
        // 身份自指 + 旧梗清理 + 两人互顶，写进稳定区，压住「机器人打架」
        assertTrue(prompt.contains("你就是「挑刺」本人"))
        assertTrue(prompt.contains("不要跟同一个人反复来回顶"))
        assertTrue(prompt.contains("别把上一段已经聊完的旧梗"))
        // 完整 SVG 画图规则 + 群聊 JSON 输出协议都进稳定区
        assertTrue(prompt.contains("你可以在群里直接画图"))
        assertTrue(prompt.contains("\"image\""))
        assertTrue(prompt.contains("方括号附件标记"))
        assertTrue(prompt.contains("\"tool_calls\""))
        // 不再出现单聊那套 file / relation / mood 字段（群聊协议不支持）
        assertFalse(prompt.contains("\"relation\": null"))
        // 纯挂名的只读成员不进「群成员」清单
        val memberBlock = prompt.substringAfter("群成员").substringBefore("本群规矩：")
        assertFalse(memberBlock.contains("挂名"))
    }

    @Test
    fun `group setting is injected before the member list`() {
        val withSetting = GroupPromptAssembler.buildSystemPrompt(
            me(), members, names, profile.copy(setting = "这是周一的办公室，大家互相叫外号"),
        )
        assertTrue(withSetting.contains("这个群的世界观"))
        assertTrue(withSetting.contains("这是周一的办公室"))
        // 世界观要压过性格标签的说法必须写进去，否则模型会忽略设定
        assertTrue(withSetting.contains("优先于你的性格标签"))
        // 没填就不出现，老群聊升级上来行为不变
        val without = GroupPromptAssembler.buildSystemPrompt(me(), members, names, profile)
        assertFalse(without.contains("这个群的世界观"))
    }

    @Test
    fun `image messages keep their images through history mapping`() {
        val history = listOf(
            MessageEntity(
                id = 1, conversationId = 7, role = "user", content = "",
                attachmentIds = "11",
            ),
            MessageEntity(id = 2, conversationId = 7, role = "assistant", content = "这图谁拍的", senderId = 1, senderName = "阿砚"),
        )
        val built = GroupPromptAssembler.buildHistory(
            selfId = 2,
            history = history,
            imageResolver = { ids -> if (ids == "11") listOf("data:image/jpeg;base64,AAA") else emptyList() },
        )
        val withImage = built.firstOrNull { it.images.isNotEmpty() }
        assertTrue("纯图片消息丢了：$built", withImage != null)
        // 正文为空时要补一句占位，否则模型只看到一串 data-url
        assertTrue(withImage!!.content.contains("发了一张图"))
        assertEquals(1, withImage.images.size)
    }

    @Test
    fun `images are degraded to text when the endpoint has no vision`() {
        val messages = listOf(
            com.rabbitc.aicompanion.core.ai.ChatMessage("user", "【我】（发了一张图）", listOf("data:image/jpeg;base64,AAA")),
        )
        val degraded = messages.degradeImagesForVision(supportsVision = false)
        assertTrue(degraded.single().images.isEmpty())
        assertTrue(degraded.single().content.contains("看不到"))
        // 支持视觉的端点原样保留
        assertEquals(1, messages.degradeImagesForVision(supportsVision = true).single().images.size)
    }

    @Test
    fun `history maps self to assistant and others to user with names`() {
        val history = listOf(
            MessageEntity(id = 1, conversationId = 7, role = "user", content = "你们觉得露营怎么样"),
            MessageEntity(id = 2, conversationId = 7, role = "assistant", content = "太无聊了", senderId = 1, senderName = "主持"),
            MessageEntity(id = 3, conversationId = 7, role = "assistant", content = "我同意", senderId = 2, senderName = "挑刺"),
        )
        val built = GroupPromptAssembler.buildHistory(selfId = 2, history)
        assertEquals(2, built.size)
        assertEquals("user", built[0].role)
        assertEquals("【我】你们觉得露营怎么样\n【主持】太无聊了", built[0].content)
        assertEquals("assistant", built[1].role)
    }

    @Test
    fun `history is balanced into alternating turns`() {
        val history = listOf(
            MessageEntity(id = 1, conversationId = 7, role = "user", content = "A"),
            MessageEntity(id = 2, conversationId = 7, role = "assistant", content = "B", senderId = 1, senderName = "主持"),
            MessageEntity(id = 3, conversationId = 7, role = "assistant", content = "C", senderId = 3, senderName = "潜水员"),
            MessageEntity(id = 4, conversationId = 7, role = "user", content = "D"),
            MessageEntity(id = 5, conversationId = 7, role = "user", content = "E"),
        )
        val built = GroupPromptAssembler.buildHistory(selfId = 2, history)
        for (i in 1 until built.size) {
            assertTrue("第 $i 条与前一条同为 ${built[i].role}", built[i].role != built[i - 1].role)
        }
        assertEquals("user", built.first().role)
        // 人类连着说两句，合并成一条 user
        assertTrue(built.last().content.contains("D"))
        assertTrue(built.last().content.contains("E"))
    }

    @Test
    fun `final messages put the trigger last and end with a user turn`() {
        val trigger = GroupPromptAssembler.triggerText("挑刺", mentioned = true, turnIndex = 3)
        val messages = GroupPromptAssembler.buildMessages(
            speaker = me(),
            members = members,
            names = names,
            profile = profile,
            history = listOf(
                MessageEntity(id = 1, conversationId = 7, role = "user", content = "露营去不去", senderId = 0),
                MessageEntity(id = 2, conversationId = 7, role = "assistant", content = "B", senderId = 1, senderName = "主持"),
            ),
            trigger = trigger,
        )
        // 第一条是群档案，触发句是最后一条 system，最后一句必须是 user
        assertEquals("system", messages.first().role)
        assertTrue(messages.first().content.contains("本群规矩"))
        assertEquals(trigger, messages[messages.lastIndex - 1].content)
        assertEquals("user", messages.last().role)
        // 历史里不能出现「按上面的格式输出 JSON」（否则模型会把它当别人说的话复述出来）
        assertFalse(messages.drop(1).dropLast(2).any { it.content.contains("按上面的格式输出 JSON") })
    }

    @Test
    fun `identical personalities get distinguishing slider tags`() {
        // 三个复制角色人设标签一样，群档案里必须能靠滑块区分，否则模型只会对刷
        val assertive = """{"styles":["黏人","傲娇"],"sliders":{"占有强度":75,"服从倾向":0}}"""
        val easygoing = """{"styles":["黏人","傲娇"],"sliders":{"占有强度":0,"服从倾向":100}}"""
        val a = GroupPromptAssembler.memberTagsOf(assertive)
        val b = GroupPromptAssembler.memberTagsOf(easygoing)
        assertTrue("同款人设没区分开：$a / $b", a != b)
        assertTrue("强占有标签缺失：$a", a.contains("爱较真") || a.contains("有主见"))
        assertTrue("随和标签缺失：$b", b.contains("随和") || b.contains("不吃醋"))
    }

    @Test
    fun `stance falls back to personality`() {
        assertTrue(GroupPromptAssembler.stanceOrDefault("", """{"styles":["毒舌"]}""").contains("挑刺"))
        assertTrue(GroupPromptAssembler.stanceOrDefault("", "{}").isNotBlank())
        assertEquals("自定义立场", GroupPromptAssembler.stanceOrDefault("自定义立场", "{}"))
    }

    @Test
    fun `forwarded records in history become readable text instead of raw json`() {
        val snapshot = com.rabbitc.aicompanion.core.forward.ForwardSnapshot(
            title = com.rabbitc.aicompanion.core.forward.ForwardSnapshot.GROUP_TITLE,
            sourceGroup = true,
            items = listOf(
                com.rabbitc.aicompanion.core.forward.ForwardItem(
                    sender = "我", mine = true, at = 1000L, text = "看这个方案", hasImage = true,
                ),
            ),
        )
        val history = listOf(
            MessageEntity(
                id = 1, conversationId = 7,
                role = com.rabbitc.aicompanion.core.forward.ForwardSnapshot.ROLE,
                content = com.rabbitc.aicompanion.core.forward.ForwardSnapshot.encode(snapshot),
            ),
            MessageEntity(id = 2, conversationId = 7, role = "assistant", content = "看到了", senderId = 2, senderName = "挑刺"),
        )
        val built = GroupPromptAssembler.buildHistory(selfId = 2, history)
        val text = built.joinToString("\n") { it.content }
        assertTrue(text.contains("【聊天记录：群聊的聊天记录】"))
        assertTrue(text.contains("看这个方案"))
        assertTrue(text.contains("[图片]"))
        assertFalse("裸 JSON 绝不能进 prompt", text.contains("[[FORWARD]]"))
    }

    @Test
    fun `location and weather are injected into the system prompt reminder`() {
        val prompt = GroupPromptAssembler.buildSystemPrompt(
            me(), members, names, profile,
            userLocation = "北京市海淀区",
            weatherContext = "【天气】晴，25℃",
        )
        assertTrue(prompt.contains("<system-reminder>"))
        assertTrue(prompt.contains("用户当前所在位置：北京市海淀区"))
        assertTrue(prompt.contains("【天气】晴，25℃"))
        assertTrue("位置天气属于可变区，应排在群档案之后",
            prompt.indexOf("群名：") < prompt.indexOf("用户当前所在位置"))

        val without = GroupPromptAssembler.buildSystemPrompt(me(), members, names, profile)
        assertFalse(without.contains("用户当前所在位置"))
        assertFalse(without.contains("<system-reminder>"))
    }

    @Test
    fun `buildMessages propagates location and weather from the caller`() {
        val messages = GroupPromptAssembler.buildMessages(
            speaker = me(),
            members = members,
            names = names,
            profile = profile,
            history = emptyList(),
            trigger = "（接一句）",
            userLocation = "上海市",
            weatherContext = "【天气】小雨",
        )
        assertTrue(messages.first().content.contains("用户当前所在位置：上海市"))
        assertTrue(messages.first().content.contains("【天气】小雨"))
    }
}
