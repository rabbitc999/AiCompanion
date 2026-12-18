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
        // 每个内置标签都要有说明——详情页点开不能是空的
        assertTrue(SystemTraits.builtinConfigOf("恋人式陪伴") != null)
    }

    @Test
    fun `every builtin label has a detailed config`() {
        // 配置补全后，五个分类的每一个内置标签都能点开看到解释和示例
        for (label in SystemTraits.ALL_LABELS) {
            val config = SystemTraits.builtinConfigOf(label)
            assertTrue("缺少内置配置：$label", config != null)
            assertTrue("缺少解释：$label", config!!.explanation.isNotBlank())
            assertTrue("缺少示例：$label", config.examples.isNotBlank())
            // id 就用标签名，内置项不进自定义目录
            assertEquals(label, config.id)
        }
    }

    @Test
    fun `builtin conflicts drive the detection rules`() {
        val rules = CustomTraits.builtinConflictRules()
        // 详情页展示的矛盾，选标签时也必须报警——两边读同一份配置
        assertTrue(rules.any { it.first == "高冷" && it.second == "黏人" })
        assertTrue(rules.any { it.first == "毒舌" && it.second == "温柔" })
        assertTrue(rules.any { it.first == "情绪稳定" && it.second == "敏感" })

        val conflicts = CompanionsViewModel.personalityConflicts(
            styles = listOf("毒舌", "温柔"),
            dynamics = emptyList(),
            emotions = listOf("情绪稳定", "敏感"),
            expressions = emptyList(),
        )
        assertEquals(2, conflicts.size)
        assertTrue(conflicts.any { it.contains("毒舌 × 温柔") })
        assertTrue(conflicts.any { it.contains("情绪稳定 × 敏感") })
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

    @Test
    fun `conflicts about a label include declarations written on the other side`() {
        val catalog = CustomTraitCatalog(
            listOf(
                trait(
                    "t1",
                    "佛系咸鱼",
                    conflicts = listOf(CustomConflict("直球", "一个随缘一个太直白")),
                ),
            ),
        )

        // 「黏人」自己没写矛盾，但内置配置里「高冷」「独立感强」都点名了它——详情里也要看得到
        val aboutClingy = CustomTraits.conflictsAbout("黏人", catalog)
        val fromGaoLeng = aboutClingy.first { it.other == "高冷" }
        assertTrue(fromGaoLeng.reason.contains("冷淡疏离"))
        assertTrue(aboutClingy.any { it.other == "独立感强" })

        // 用户写在自定义标签上的指向，内置标签详情也要看到，且方向要翻过来
        val aboutDirect = CustomTraits.conflictsAbout("直球", catalog)
        val fromCustom = aboutDirect.first { it.other == "佛系咸鱼" }
        assertEquals("一个随缘一个太直白", fromCustom.reason)
        // 内置配置里「直球」也点名了「腹黑」，一并列出来
        assertTrue(aboutDirect.any { it.other == "腹黑" })

        // 自己声明的那一侧照常显示
        assertTrue(CustomTraits.conflictsAbout("高冷", catalog).any { it.other == "黏人" })

        // 和谁都无关的标签不该凭空冒出矛盾
        assertTrue(CustomTraits.conflictsAbout("傲娇", catalog).isEmpty())
    }

    @Test
    fun `identical conflict declarations are not repeated`() {
        val duplicate = CustomConflict("直球", "同样的原因")
        val catalog = CustomTraitCatalog(
            listOf(trait(conflicts = listOf(duplicate, duplicate.copy()))),
        )
        assertEquals(1, CustomTraits.conflictsAbout("佛系咸鱼", catalog).size)
    }

    @Test
    fun `conflicts from other labels exclude own declarations`() {
        val catalog = CustomTraitCatalog(
            listOf(
                trait("t1", "佛系咸鱼", conflicts = listOf(CustomConflict("直球", "一个随缘一个太直白"))),
            ),
        )
        // 用户写在自定义标签上的指向，方向要翻过来
        assertEquals(
            listOf(CustomConflict("佛系咸鱼", "一个随缘一个太直白")),
            CustomTraits.conflictsFromOthers("直球", catalog),
        )
        // 内置标签之间同样算「写在别处」
        assertTrue(CustomTraits.conflictsFromOthers("黏人", catalog).any { it.other == "高冷" })
        // 本标签自己声明的不混进来
        assertTrue(CustomTraits.conflictsFromOthers("佛系咸鱼", catalog).isEmpty())
    }

    @Test
    fun `foreign conflicts carry author id and index for editing in original direction`() {
        val catalog = CustomTraitCatalog(
            listOf(
                trait("b-id", "B", conflicts = listOf(CustomConflict("A", "理由一"))),
                trait("c-id", "C", conflicts = listOf(CustomConflict("A", "理由二"))),
            ),
        )
        // B 写了 B→A，从 A 看要能拿到「作者=B、第 0 条、原方向 B→A」，跳过去锁定目标 A
        val aboutA = CustomTraits.foreignConflictsAbout("A", catalog)
        assertEquals(2, aboutA.size)
        val fromB = aboutA.first { it.ownerLabel == "B" }
        assertEquals("b-id", fromB.ownerId)
        assertEquals(0, fromB.index)
        assertEquals("A", fromB.conflict.other)
        assertEquals("理由一", fromB.conflict.reason)

        // 内置标签写的声明没有 id（只读），界面据此不给箭头
        val fromBuiltin = CustomTraits.foreignConflictsAbout("黏人", catalog)
            .first { it.ownerLabel == "高冷" }
        assertEquals(null, fromBuiltin.ownerId)
        assertEquals("黏人", fromBuiltin.conflict.other)
    }
}
