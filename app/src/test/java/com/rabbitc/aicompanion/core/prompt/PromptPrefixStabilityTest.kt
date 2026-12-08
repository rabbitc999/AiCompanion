package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * system prompt 的**缓存前缀**布局。
 *
 * DeepSeek 按输入前缀匹配算缓存命中，命中价只有未命中的 1/50。
 * 实测一天：4.31 亿命中 tokens 花 ¥8.69，3,550 万未命中 tokens 花 ¥35.78。
 *
 * 根因是「好感度」排在 system prompt 第 2 段，AI 每改一次分，后面全部重算。
 * 所以口径是：**不变的放前面，会变的放最后。**
 *
 * 这几条断言防止有人把好感度挪回前面。
 */
class PromptPrefixStabilityTest {

    private fun companion(affinity: Int) = CompanionEntity(
        id = 1,
        name = "小雪",
        personalityJson = RelationCodec.write(
            "{}",
            RelationProfile(RelationKind.BESTIE, affinity, "她是我的老朋友", "FEMALE", "MALE"),
        ),
    )

    private fun prompt(affinity: Int, memories: List<MemoryEntity> = emptyList()): String =
        PromptAssembler.buildSystemPrompt(companion(affinity), memories, emptyList())

    // ---------------------------------------------------------------- 前缀稳定

    @Test
    fun `changing affinity keeps the prefix identical`() {
        // 这是本次优化的核心：好感度变了，但稳定区一个字节都不能变
        val low = prompt(30)
        val high = prompt(70)

        // 找到两者的第一个差异位置
        val commonLen = low.zip(high).takeWhile { (a, b) -> a == b }.size
        val total = minOf(low.length, high.length)

        // 断言的是**分叉点落在哪里**，而不是比例。
        //
        // 比例会被「稳定区有多长」稀释：v1.2.1 把长文本和关系标记挪进可变区后，
        // 稳定区变短，同样正确的结构从 97% 掉到 82%。比例阈值会误报。
        // 真正要守住的是：分叉点必须正好在「好感度」那一行之前。
        val diverged = low.substring(commonLen)
        // 分叉点之后紧跟的就是数值本身（「- 好感度：」这几个字是双方共有的）
        assertTrue(
            "分叉点落错了：应紧接在「- 好感度：」之后，实际接的是「${diverged.take(20)}」",
            diverged.startsWith("30/100"),
        )
        // 分叉点之前必须完全不包含好感度数值
        val prefix = low.substring(0, commonLen)
        assertTrue("好感度 30 跑进了稳定区", !prefix.contains("好感度：30"))
        assertTrue("好感度 70 跑进了稳定区", !high.substring(0, commonLen).contains("好感度：70"))
        // 且分叉点必须落在「- 好感度：」这个锚点之后
        assertTrue("稳定区里没出现好感度锚点", prefix.trimEnd().endsWith("- 好感度："))
    }

    @Test
    fun `affinity appears only near the end`() {
        val p = prompt(62)
        val affinityIdx = p.indexOf("好感度：62/100")
        assertTrue("好感度数值没出现在 prompt 里", affinityIdx > 0)

        // 不按比例判断「靠后」：比例会被好感度之后的文案长度稀释——
        // 关系标记说明、降格时机等可变区文案一长，好感度的相对位置就被拉前，
        // 但它在结构上的位置没变。真正要守住的是「好感度之后只有可变区」：
        // 好感度这行必须紧跟在【你此刻对对方的感觉】标题之后，而不是跑到稳定区。
        val feelingIdx = p.indexOf("【你此刻对对方的感觉】")
        assertTrue("好感度标题没找到", feelingIdx > 0)
        assertTrue(
            "好感度必须紧跟在可变区标题之后",
            affinityIdx - feelingIdx < 20,
        )
        // 且它之后应该还有内容（情绪 / 关系标记），证明它确实在末尾区段而非最后一行硬凑
        assertTrue("好感度之后应还有可变区文案", affinityIdx < p.length - 100)
    }

    @Test
    fun `stable sections come before volatile ones`() {
        val p = prompt(50)
        val identity = p.indexOf("你是「小雪」")
        val relationKind = p.indexOf("你们的关系：闺蜜")
        val styleRule = p.indexOf("表达规范")
        val drawRule = p.indexOf("你可以直接画图")
        val boundary = p.indexOf("边界：")
        val affinity = p.indexOf("好感度：50/100")
        val feeling = p.indexOf("【你此刻对对方的感觉】")

        for ((name, idx) in listOf(
            "身份" to identity, "关系称谓" to relationKind, "表达规范" to styleRule,
            "画图能力" to drawRule, "边界" to boundary, "好感度" to affinity, "感觉段" to feeling,
        )) {
            assertTrue("$name 段没找到", idx >= 0)
        }

        // 稳定区内部顺序
        assertTrue("身份应在关系称谓前", identity < relationKind)
        assertTrue("关系称谓应在表达规范前", relationKind < styleRule)
        assertTrue("表达规范应在画图能力前", styleRule < drawRule)
        assertTrue("画图能力应在边界前", drawRule < boundary)

        // 可变区必须在所有稳定区之后
        assertTrue("好感度必须在边界之后", affinity > boundary)
        assertTrue("感觉段必须在边界之后", feeling > boundary)
    }

    // ---------------------------------------------------------------- 内容没丢

    @Test
    fun `both relation kind and affinity are still present`() {
        // 挪位置不等于删内容——模型仍然要能同时看到称谓和好感度
        val p = prompt(62)
        assertTrue("缺关系称谓", p.contains("闺蜜"))
        assertTrue("缺好感度数值", p.contains("62/100"))
    }

    @Test
    fun `tone hint still follows the tier`() {
        // 档位语气是「数值怎么变成语气」的唯一出口，挪到末尾后必须还在
        val warm = prompt(95)
        assertTrue("高好感度应有对应的语气", warm.contains("毫不保留") || warm.contains("非常深"))
        val cold = prompt(5)
        assertTrue("低好感度应有冷淡语气", cold.contains("冷淡") || cold.contains("保持距离"))
    }

    @Test
    fun `roleplay doc starts the volatile zone`() {
        // 长文本可能被频繁修改：不能进稳定 system，否则整段前缀缓存失效
        val stable = PromptAssembler.buildStableSystemPrompt(companion(30))
        assertFalse("扮演资料不应再进稳定区", stable.contains("她是我的老朋友"))

        val volatile = PromptAssembler.buildVolatileContext(
            companion = companion(30),
            memories = emptyList(),
            insights = emptyList(),
        )
        assertTrue(
            "扮演资料应是动态区第一块，实际开头：${volatile.take(40)}",
            volatile.trimStart().startsWith("角色设定资料"),
        )

        // 合并后的最终 prompt 里仍要排在好感度前面
        val p = prompt(30)
        val roleplay = p.indexOf("她是我的老朋友")
        val affinity = p.indexOf("好感度：30/100")
        assertTrue("扮演资料没注入", roleplay > 0)
        assertTrue("扮演资料应在好感度之前", roleplay < affinity)
    }

    @Test
    fun `custom note also stays out of the stable prefix`() {
        val c = CompanionEntity(
            id = 1,
            name = "小雪",
            personalityJson = """{"customNote":"怕冷，冬天喜欢热牛奶"}""",
        )
        val stable = PromptAssembler.buildStableSystemPrompt(c)
        assertFalse("补充设定不应再进稳定区", stable.contains("怕冷"))

        val volatile = PromptAssembler.buildVolatileContext(
            companion = c,
            memories = emptyList(),
            insights = emptyList(),
        )
        assertTrue("补充设定应进动态区", volatile.contains("补充设定：怕冷，冬天喜欢热牛奶"))
    }

    @Test
    fun `memories come after affinity`() {
        val mem = MemoryEntity(
            companionId = 1, category = "喜好", content = "喜欢喝美式",
            confirmed = true, enabled = true,
        )
        val p = prompt(50, listOf(mem))
        val affinity = p.indexOf("好感度：50/100")
        val memory = p.indexOf("喜欢喝美式")
        assertTrue("记忆没注入", memory > 0)
        assertTrue("记忆应在好感度之后（也属可变区）", memory > affinity)
    }

    @Test
    fun `directive instruction is kept`() {
        // 这条最容易被重构弄丢：丢了模型就永远不填 relation
        val p = prompt(50)
        assertTrue("缺少 relation 字段说明", p.contains("relation 字段"))
    }

    @Test
    fun `locked relation still suppresses directive`() {
        val locked = PromptAssembler.buildSystemPrompt(
            companion(50), emptyList(), emptyList(), relationLocked = true,
        )
        assertTrue("锁定时不该教模型改关系", !locked.contains("\"delta\""))
        assertTrue("锁定时应说明已锁", locked.contains("锁定"))
    }

    @Test
    fun `unrelated fields do not break the prefix`() {
        // 同一角色的两次请求，只要好感度不变，prompt 必须完全一致
        assertEquals(prompt(44), prompt(44))
    }
}
