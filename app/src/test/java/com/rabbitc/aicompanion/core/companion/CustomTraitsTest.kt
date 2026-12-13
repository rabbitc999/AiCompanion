package com.rabbitc.aicompanion.core.companion

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import com.rabbitc.aicompanion.ui.companion.CompanionsViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自定义性格标签：选项合并、冲突声明、解释示例注入 prompt。 */
class CustomTraitsTest {

    @After
    fun tearDown() {
        // 进程内缓存是全局的，别把自定义标签漏给别的测试。
        CustomTraitsStore.install(CustomTraitCatalog())
    }

    private fun trait(
        id: String = "t1",
        label: String = "佛系咸鱼",
        category: CustomTraitCategory = CustomTraitCategory.STYLE,
        explanation: String = "",
        examples: String = "",
        conflicts: List<CustomConflict> = emptyList(),
    ) = CustomTrait(id, category, label, explanation, examples, conflicts)

    @Test
    fun `custom options are appended after system ones`() {
        val catalog = CustomTraitCatalog(
            listOf(
                trait(),
                trait("t2", "随缘修仙", CustomTraitCategory.STYLE),
                trait("t3", "话很少", CustomTraitCategory.SLIDER),
            ),
        )
        val styles = CustomTraits.options(catalog, CustomTraitCategory.STYLE)
        assertTrue(styles.containsAll(SystemTraits.STYLES))
        assertTrue(styles.contains("佛系咸鱼"))
        assertTrue(styles.contains("随缘修仙"))
        assertEquals(2, styles.size - SystemTraits.STYLES.size)

        val sliders = CustomTraits.options(catalog, CustomTraitCategory.SLIDER)
        assertTrue(sliders.containsAll(SystemTraits.SLIDERS))
        assertTrue(sliders.contains("话很少"))
        // 自定义标签不该串到别的分类
        assertFalse(sliders.contains("佛系咸鱼"))
    }

    @Test
    fun `validate rejects blank, long, system and duplicate labels`() {
        val catalog = CustomTraitCatalog(listOf(trait()))
        assertTrue(CustomTraits.validateLabel("  ", catalog) != null)
        assertTrue(CustomTraits.validateLabel("超长的标签名字超过十二个字了啊", catalog) != null)
        assertTrue(CustomTraits.validateLabel("高冷", catalog) != null) // 内置
        assertTrue(CustomTraits.validateLabel("佛系咸鱼", catalog) != null) // 重复
        assertTrue(CustomTraits.validateLabel("佛系咸鱼", catalog, editingId = "t1") == null) // 改名允许保留原名
        assertTrue(CustomTraits.validateLabel("摆烂大师", catalog) == null)
    }

    @Test
    fun `declared conflicts are written into warning`() {
        val catalog = CustomTraitCatalog(
            listOf(
                trait(
                    conflicts = listOf(
                        CustomConflict("高冷", "一个冷淡疏离，一个时刻粘人"),
                    ),
                ),
            ),
        )
        val rules = CustomTraits.conflictRules(catalog)
        assertEquals(1, rules.size)
        val conflicts = CompanionsViewModel.personalityConflicts(
            styles = listOf("佛系咸鱼", "高冷"),
            dynamics = emptyList(),
            emotions = emptyList(),
            expressions = emptyList(),
            customRules = rules,
        )
        assertTrue(conflicts.any { it.contains("佛系咸鱼 × 高冷") })
        assertTrue(conflicts.any { it.contains("冷淡疏离") })
    }

    @Test
    fun `declared conflict only fires when both labels selected`() {
        val catalog = CustomTraitCatalog(
            listOf(trait(conflicts = listOf(CustomConflict("高冷", "")))),
        )
        val single = CompanionsViewModel.personalityConflicts(
            styles = listOf("佛系咸鱼"),
            dynamics = emptyList(),
            emotions = emptyList(),
            expressions = emptyList(),
            customRules = CustomTraits.conflictRules(catalog),
        )
        assertTrue(single.isEmpty())
    }

    @Test
    fun `explanation and examples are injected into system prompt`() {
        val catalog = CustomTraitCatalog(
            listOf(
                trait(
                    explanation = "遇事不争不抢，常说随便都行",
                    examples = "都行，你决定就好",
                ),
            ),
        )
        CustomTraitsStore.install(catalog)
        val companion = CompanionEntity(
            name = "小咸",
            personalityJson = """{"styles":["佛系咸鱼"]}""",
        )
        val prompt = PromptAssembler.buildSystemPrompt(companion)
        assertTrue(prompt.contains("自定义性格标签的具体含义"))
        assertTrue(prompt.contains("遇事不争不抢"))
        assertTrue(prompt.contains("都行，你决定就好"))
    }

    @Test
    fun `guide skips traits that are not selected`() {
        val catalog = CustomTraitCatalog(
            listOf(trait(explanation = "遇事不争不抢", examples = "都行")),
        )
        CustomTraitsStore.install(catalog)
        val companion = CompanionEntity(
            name = "小咸",
            personalityJson = """{"styles":["温柔"]}""",
        )
        val prompt = PromptAssembler.buildSystemPrompt(companion)
        assertFalse(prompt.contains("自定义性格标签的具体含义"))
        assertFalse(prompt.contains("遇事不争不抢"))
    }

    @Test
    fun `guide works for group stable prompt too`() {
        val catalog = CustomTraitCatalog(
            listOf(trait(explanation = "遇事不争不抢")),
        )
        CustomTraitsStore.install(catalog)
        val companion = CompanionEntity(
            name = "小咸",
            personalityJson = """{"styles":["佛系咸鱼"]}""",
        )
        val prompt = PromptAssembler.buildGroupStablePrompt(companion)
        assertTrue(prompt.contains("自定义性格标签的具体含义"))
        assertTrue(prompt.contains("遇事不争不抢"))
    }

    @Test
    fun `multiple conflicts with different reasons are all kept`() {
        val conflicts = listOf(
            CustomConflict("高冷", "一个冷淡疏离，一个时刻粘人"),
            CustomConflict("主动型", "一个抢着推进，一个随缘等待"),
        )
        val catalog = CustomTraitCatalog(listOf(trait(conflicts = conflicts)))
        val rules = CustomTraits.conflictRules(catalog)
        assertEquals(2, rules.size)
        assertEquals("佛系咸鱼", rules[0].first)
        assertEquals("高冷", rules[0].second)
        assertEquals("主动型", rules[1].second)
        assertEquals("一个冷淡疏离，一个时刻粘人", rules[0].third)
        assertEquals("一个抢着推进，一个随缘等待", rules[1].third)
    }

    @Test
    fun `builtin configs are readable but kept out of custom catalog`() {
        val system = SystemTraits.builtinConfigOf("傲娇")
        assertTrue(system != null)
        assertTrue(system!!.explanation.contains("嘴上不饶人"))
        assertTrue(system.examples.isNotEmpty())
        assertTrue(system.id == "傲娇") // 内置项 id 就是标签名，不带 sys- 前缀
        // 内置标签不能进自定义目录
        assertTrue(CustomTraits.validateLabel("傲娇", CustomTraitCatalog()) != null)
        // 没有额外说明的内置标签返回 null，不会凭空造一条
        assertTrue(SystemTraits.builtinConfigOf("恋人式陪伴") == null)
    }

    @Test
    fun `conflicts survive intent json round trip`() {
        val conflicts = listOf(
            CustomConflict("高冷", "一个冷淡疏离，一个时刻粘人"),
            CustomConflict("主动型", ""),
        )
        val restored = CustomTraits.decodeConflicts(CustomTraits.encodeConflicts(conflicts))
        assertEquals(conflicts, restored)
    }

    @Test
    fun `malformed or blank conflict json falls back to empty`() {
        assertTrue(CustomTraits.decodeConflicts(null).isEmpty())
        assertTrue(CustomTraits.decodeConflicts("  ").isEmpty())
        assertTrue(CustomTraits.decodeConflicts("{not json}").isEmpty())
    }

    @Test
    fun `guide is capped and keeps selected order`() {
        val traits = (1..30).map { i ->
            trait("t$i", "标签$i", explanation = "解释$i".repeat(30))
        }
        val guide = CustomTraits.guide(traits.map { it.label }, CustomTraitCatalog(traits))
        assertTrue(guide.length <= CustomTraits.GUIDE_LIMIT + 80) // 允许标题那一行
        assertTrue(guide.contains("标签1"))
    }
}
