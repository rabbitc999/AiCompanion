package com.rabbitc.aicompanion.core.relation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AI 改关系的**端到端口径**测试：从模型原始输出，到最终落库的关系档案。
 *
 * 覆盖用户提的两个诉求：
 * - 「机器人可以修改自己的关系阶段和关系定义」→ 没锁时确实能改；
 * - 「用户可以设置不能修改」→ 锁上后一个字都改不了。
 *
 * 这里不碰 Room，但把 `ChatViewModel.applyRelationDirective` 里那条处理链原样走了一遍，
 * 逻辑变了这些用例会先红。
 */
class RelationEndToEndTest {

    /** 复刻 ChatViewModel 处理一条模型回复的过程。 */
    private fun handle(
        reply: String,
        current: RelationProfile,
        locked: Boolean,
    ): Pair<RelationProfile, String> {
        val (body, directive) = RelationDirective.parseAndStrip(reply)
        // 正文里绝不能残留哨兵——这是用户能直接看到的东西
        assertFalse("正文残留了哨兵：$body", body.contains("<<REL"))
        val (updated, note) = RelationRules.apply(current, directive, RelationPolicy(locked = locked))
        return updated to note
    }

    @Test
    fun `ai expresses warmth and score goes up`() {
        val (p, note) = handle(
            "谢谢你记得我说过的话。\n<<REL:delta=4,reason=被记住了>>",
            RelationProfile(RelationKind.FRIEND, 40),
            locked = false,
        )
        assertEquals(44, p.affinity)
        assertTrue(note.contains("+4"))
    }

    @Test
    fun `ai expresses dislike and score goes down`() {
        val (p, _) = handle(
            "随便你吧。\n<<REL:delta=-3>>",
            RelationProfile(RelationKind.FRIEND, 40),
            locked = false,
        )
        assertEquals(37, p.affinity)
    }

    @Test
    fun `ai changes its own relation kind when affinity allows`() {
        // 好感度 65 的「朋友」，AI 说「算闺蜜了」——应该生效（门槛 40）
        val (p, note) = handle(
            "那这算我们说好的了哈。\n<<REL:kind=BESTIE,delta=2,reason=聊到心里话了>>",
            RelationProfile(RelationKind.FRIEND, 65),
            locked = false,
        )
        assertEquals(RelationKind.BESTIE, p.kind)
        assertEquals(67, p.affinity)
        assertTrue(note.contains("闺蜜"))
    }

    @Test
    fun `ai can promote to lover when user commits even at low affinity`() {
        // 去掉好感度门槛：用户说「我们在一起吧」、AI 给了理由，就真的能改成情侣。
        // 够不够成熟由 prompt 软约束让模型判断，代码不再拿数字卡。
        val (p, note) = handle(
            "我们在一起吧。\n<<REL:kind=LOVER,delta=5,reason=用户主动表白，说不想只做朋友>>",
            RelationProfile(RelationKind.FRIEND, 30),
            locked = false,
        )
        assertEquals("用户承诺后类型该变", RelationKind.LOVER, p.kind)
        assertTrue(note.contains("情侣"))
    }

    @Test
    fun `locked blocks both kind and score from ai`() {
        val before = RelationProfile(RelationKind.FRIEND, 40)
        val (p, note) = handle(
            "我们绝交吧。\n<<REL:kind=ENEMY,delta=-5,reason=你太过分了>>",
            before,
            locked = true,
        )
        assertEquals("锁定后类型不变", before.kind, p.kind)
        assertEquals("锁定后数值不变", before.affinity, p.affinity)
        assertTrue(note.contains("锁定"))
    }

    @Test
    fun `normal reply without sentinel changes nothing`() {
        val before = RelationProfile(RelationKind.FRIEND, 40)
        val (p, _) = handle("今天天气不错。", before, locked = false)
        assertEquals(before, p)
    }

    @Test
    fun `devoted affinities cap out`() {
        val (p, _) = handle(
            "<<REL:delta=5>>",
            RelationProfile(RelationKind.LOVER, 99),
            locked = false,
        )
        assertEquals(Affinity.MAX, p.affinity)
    }

    @Test
    fun `sentinel spanning multiple lines is still stripped`() {
        // 模型偶尔会把哨兵包在正文中间
        val (body, d) = RelationDirective.parseAndStrip("前半句\n<<REL:delta=2>>\n后半句")
        assertFalse(body.contains("<<REL"))
        assertEquals(2, d!!.delta)
    }
}
