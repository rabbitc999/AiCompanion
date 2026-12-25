package com.rabbitc.aicompanion.core.relation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AI 改关系的**端到端口径**测试：从模型原始输出，到最终落库的关系档案。
 *
 * 覆盖用户提的两个诉求：
 * - 「机器人可以修改自己的关系」→ 没锁、有理由时确实能改称谓；
 * - 「用户可以设置不能修改」→ 锁上后一个字都改不了。
 *
 * 这里不碰 Room，但把 `ChatViewModel.commitRelation()` 里那条处理链原样走了一遍，
 * 逻辑变了这些用例会先红。
 */
class RelationEndToEndTest {

    /** 复刻 ChatViewModel 处理一条模型回复的过程。 */
    private fun handle(
        reply: String,
        current: RelationProfile,
        locked: Boolean,
        recentUserTexts: List<String> = emptyList(),
    ): Pair<RelationProfile, String> {
        val (body, directive) = RelationDirective.parseAndStrip(reply)
        // 正文里绝不能残留哨兵——这是用户能直接看到的东西
        assertFalse("正文残留了哨兵：$body", body.contains("<<REL"))
        return RelationRules.apply(
            current, directive, RelationPolicy(locked = locked),
            recentUserTexts = recentUserTexts,
        )
    }

    @Test
    fun `ai changes kind with reason`() {
        val (p, note) = handle(
            "那这算我们说好的了哈。\n<<REL:kind=BESTIE,delta=2,reason=聊到心里话了>>",
            RelationProfile(RelationKind.FRIEND),
            locked = false,
        )
        assertEquals(RelationKind.BESTIE, p.kind)
        assertTrue(note.contains("闺蜜"))
        assertFalse(p.toString().contains("affinity"))
    }

    @Test
    fun `ai can promote to lover when user commits`() {
        val (p, note) = handle(
            "我们在一起吧。\n<<REL:kind=LOVER,reason=用户主动表白，说不想只做朋友>>",
            RelationProfile(RelationKind.FRIEND),
            locked = false,
            recentUserTexts = listOf("我们在一起吧"),
        )
        assertEquals("用户承诺后类型该变", RelationKind.LOVER, p.kind)
        assertTrue(note.contains("情侣"))
    }

    @Test
    fun `locked blocks kind changes from ai`() {
        val before = RelationProfile(RelationKind.FRIEND)
        val (p, note) = handle(
            "我们绝交吧。\n<<REL:kind=ENEMY,reason=你太过分了>>",
            before,
            locked = true,
            recentUserTexts = listOf("我们绝交吧"),
        )
        assertEquals("锁定后类型不变", before.kind, p.kind)
        assertTrue(note.contains("锁定"))
    }

    @Test
    fun `normal reply without sentinel changes nothing`() {
        val before = RelationProfile(RelationKind.FRIEND)
        val (p, _) = handle("今天天气不错。", before, locked = false)
        assertEquals(before, p)
    }

    @Test
    fun `legacy delta-only sentinel is stripped and ignored`() {
        val (body, d) = RelationDirective.parseAndStrip("前半句\n<<REL:delta=2>>\n后半句")
        assertFalse(body.contains("<<REL"))
        assertEquals(null, d?.kind)
    }

    @Test
    fun `sentinel spanning multiple lines is still stripped`() {
        val (body, d) = RelationDirective.parseAndStrip(
            "前半句\n<<REL:kind=BRO,reason=聊得来>>\n后半句",
        )
        assertFalse(body.contains("<<REL"))
        assertEquals(RelationKind.BRO, d!!.kind)
    }
}
