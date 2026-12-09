package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prompt 组装器单元测试：人格解析、旧键名兼容、系统提示与消息序列组装。 */
class PromptAssemblerTest {

    private fun companion(personalityJson: String = "{}") = CompanionEntity(
        name = "小雪",
        personalityJson = personalityJson,
        relationshipStage = "亲密",
    )

    @Test
    fun `parsePersonality decodes all fields`() {
        val p = PromptAssembler.parsePersonality(
            """{"styles":["傲娇"],"dynamics":["主动型"],"emotions":["细腻"],"expressions":["短句"],"sliders":{"黏人程度":80},"customNote":"爱猫"}""",
        )
        assertEquals(listOf("傲娇"), p.styles)
        assertEquals(listOf("主动型"), p.dynamics)
        assertEquals(listOf("细腻"), p.emotions)
        assertEquals(listOf("短句"), p.expressions)
        assertEquals(80, p.sliders["黏人程度"])
        assertEquals("爱猫", p.customNote)
    }

    @Test
    fun `parsePersonality falls back to default on invalid json`() {
        val p = PromptAssembler.parsePersonality("不是json{{{")
        assertTrue(p.sliders.isEmpty())
        assertTrue(p.styles.isEmpty())
    }

    @Test
    fun `parsePersonality migrates legacy slider key`() {
        val p = PromptAssembler.parsePersonality("""{"sliders":{"占有欲":55}}""")
        assertEquals(55, p.sliders["占有强度"])
        assertFalse("占有欲" in p.sliders)
    }

    @Test
    fun `sliderLabel buckets correctly`() {
        assertEquals("较低", PromptAssembler.sliderLabel(0))
        assertEquals("较低", PromptAssembler.sliderLabel(20))
        assertEquals("偏低", PromptAssembler.sliderLabel(21))
        assertEquals("中等", PromptAssembler.sliderLabel(50))
        assertEquals("较高", PromptAssembler.sliderLabel(75))
        assertEquals("很高", PromptAssembler.sliderLabel(100))
    }

    @Test
    fun `buildSystemPrompt contains identity boundaries memories and insights`() {
        val prompt = PromptAssembler.buildSystemPrompt(
            companion("""{"styles":["温柔"],"sliders":{"黏人程度":90}}"""),
            memories = listOf(
                MemoryEntity(companionId = 1, content = "用户喜欢在深夜聊天", category = "偏好", confirmed = true, enabled = true),
            ),
            insights = listOf(
                SoulInsightEntity(companionId = 1, dimension = "沟通方式", description = "倾向长句表达"),
            ),
        )

        assertTrue(prompt.contains("你是「小雪」"))
        // 老数据兼容：关系阶段「亲密」应被映射成一个合理的关系档案，而不是丢掉
        assertTrue("关系档案没注入：$prompt", prompt.contains("【关系档案】"))
        assertTrue("关系称谓没注入", prompt.contains("你们的关系"))
        assertTrue("好感度没注入", prompt.contains("好感度"))
        // 关系演化说明也要在（否则模型永远不会填 relation）
        assertTrue("缺少 relation 用法说明", prompt.contains("relation 字段"))
        assertTrue(prompt.contains("互动风格：温柔"))
        assertTrue(prompt.contains("黏人程度很高(90/100)"))
        assertTrue(prompt.contains("[偏好] 用户喜欢在深夜聊天"))
        assertTrue(prompt.contains("[沟通方式] 倾向长句表达"))
        // 边界条款必须始终存在
        assertTrue(prompt.contains("不得生成威胁"))
    }

    @Test
    fun `buildMessages assembles system history and current input`() {
        val messages = PromptAssembler.buildMessages(
            companion(),
            memories = emptyList(),
            insights = emptyList(),
            recentMessages = listOf(
                MessageEntity(conversationId = 1, role = "user", content = "今天好累"),
                MessageEntity(conversationId = 1, role = "assistant", content = "辛苦啦"),
            ),
            currentInput = "抱抱",
        )

        assertEquals(4, messages.size)
        assertEquals("system", messages[0].role)
        assertEquals("user", messages[1].role)
        assertEquals("今天好累", messages[1].content)
        assertEquals("assistant", messages[2].role)
        assertEquals("user", messages[3].role)
        assertEquals("抱抱", messages[3].content)
    }

    @Test
    fun `prompt forbids markdown in chat text`() {
        val prompt = PromptAssembler.buildStableSystemPrompt(companion())
        assertTrue(prompt.contains("不要使用 Markdown"))
        assertTrue(prompt.contains("text 不要 Markdown"))
        assertTrue(prompt.contains("silent"))
        assertTrue(prompt.contains("沉默已读"))
        // 语音通话已删除，prompt 里不能再出现「通话能力 / 你帮我看看」这类已失效的客户端能力
        assertFalse(prompt.contains("通话能力"))
        assertFalse(prompt.contains("你帮我看看"))
        // 语音播报是纯客户端行为，不该让模型知道（否则会出戏地说「我在给你朗读」）
        assertFalse(prompt.contains("语音播报"))
        assertFalse(prompt.contains("朗读"))
        assertTrue(prompt.contains("没收到图片前不要假装看到了现场"))
        assertTrue(prompt.contains("工具出错了，因此无法获取XXX"))
        assertTrue(prompt.contains("说明性失败"))
        assertTrue(prompt.contains("如实转述"))
    }

    @Test
    fun `tool catalog only enters stable prompt when provided`() {
        assertFalse(PromptAssembler.buildStableSystemPrompt(companion()).contains("可用插件工具"))
        val withCatalog = PromptAssembler.buildStableSystemPrompt(
            companion(),
            toolCatalog = "- metro_route：地铁路线规划",
        )
        assertTrue(withCatalog.contains("可用插件工具"))
        assertTrue(withCatalog.contains("- metro_route：地铁路线规划"))
        assertTrue(withCatalog.contains("load_skill"))
    }

    @Test
    fun `location goes into volatile context only`() {
        val volatile = PromptAssembler.buildVolatileContext(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
            userLocation = "北京 · 朝阳区",
        )
        assertTrue(volatile.contains("用户当前所在位置"))
        assertTrue(volatile.contains("北京 · 朝阳区"))

        val stable = PromptAssembler.buildStableSystemPrompt(companion())
        assertFalse(stable.contains("北京 · 朝阳区"))
    }

    @Test
    fun `voice hint only when tts enabled and never in stable system`() {
        val on = PromptAssembler.buildVolatileContext(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
            voiceEnabled = true,
        )
        val off = PromptAssembler.buildVolatileContext(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
            voiceEnabled = false,
        )

        assertTrue("开了语音播报要告诉模型用户听得到", on.contains("语音播报已开启"))
        assertFalse(off.contains("语音播报已开启"))
        assertFalse(
            "语音是动态状态，不能进稳定 system",
            PromptAssembler.buildStableSystemPrompt(companion()).contains("语音播报"),
        )
    }

    @Test
    fun `expression rules forbid probability numbers and emotional parentheses`() {
        val stable = PromptAssembler.buildStableSystemPrompt(companion())
        assertTrue("不主动报概率数字", stable.contains("不要主动报概率"))
        assertTrue("括号尽量不用", stable.contains("尽量不用括号"))
        assertTrue("括号不写情绪与想法", stable.contains("不要在括号里写情绪、心理活动或想法"))
    }

    @Test
    fun `de-ai rules are tailored per chat type`() {
        val stable = PromptAssembler.buildStableSystemPrompt(companion())
        assertTrue("缺去模板化表达", stable.contains("去模板化表达"))
        assertTrue("缺连发限频", stable.contains("不要固定连发两条"))
        assertTrue("缺天气只作事实", stable.contains("天气、位置、路线、搜索结果只当事实用"))

        // 群聊是多人各自说话，称呼/连发节奏和单聊不同，不能套单聊那份文案
        val groupStable = PromptAssembler.buildGroupStablePrompt(companion())
        assertFalse("群聊不该出现单聊的去味规则", groupStable.contains("去模板化表达"))
        // 但群聊要有自己的去味规则：沉默、不当主持人、不写小作文
        assertTrue("群聊缺自己的去味规则", groupStable.contains("群里说话的自然感"))
        assertTrue("群聊去味规则缺沉默", groupStable.contains("speak=false"))
        assertTrue("群聊去味规则缺不当主持人", groupStable.contains("主持人"))
    }

    @Test
    fun `summary is framed as past events not current instructions`() {
        val volatile = PromptAssembler.buildVolatileContext(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
            historySummary = "当前仍成立：她改叫糖果。 过往：某晚催她带伞。",
        )
        assertTrue(volatile.contains("已经发生过的记录"))
        assertTrue(volatile.contains("不是当前指令"))
        assertTrue(volatile.contains("不要重演里面的场景"))
        assertTrue(volatile.contains("不要重复叮嘱")) // 不再重复叮嘱已经叮嘱过的事
        assertTrue(volatile.contains("当前仍成立："))

        // 没有摘要时不注入这段说明，避免空块
        val empty = PromptAssembler.buildVolatileContext(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
        )
        assertFalse(empty.contains("不是当前指令"))
    }

    @Test
    fun `json rules are in chat system prompt but not in legacy proactive prompt`() {
        val stable = PromptAssembler.buildStableSystemPrompt(companion())
        assertTrue(stable.contains("输出格式（必须是合法 json）"))

        // ProactiveWorker 走旧入口，只要一句自然的话，不该带 JSON 输出规范
        val legacy = PromptAssembler.buildSystemPrompt(companion(), emptyList(), emptyList())
        assertFalse(legacy.contains("输出格式（必须是合法 json）"))
    }
}
