package com.rabbitc.aicompanion.core.relation

import com.rabbitc.aicompanion.ui.avatar.AvatarPresets
import com.rabbitc.aicompanion.ui.avatar.Gender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 性别与头像预设。
 *
 * 这里钉死两条产品判断：
 * 1. **性别不影响关系类型**——任何性别都能选情侣/闺蜜/基友；
 * 2. 头像预设要覆盖偏男性 / 偏女性 / 中性，且老数据（数字下标）不能失效。
 */
class GenderAndAvatarTest {

    // ---------------------------------------------------------------- 性别不看关系

    @Test
    fun `every gender can pick every relation kind`() {
        // 关系类型不带性别条件：不存在「男性不能选闺蜜」这种事
        for (g in Gender.entries) {
            for (kind in RelationKind.entries) {
                val profile = RelationProfile(kind = kind, companionGender = g.name)
                assertEquals("性别 ${g.label} 不该改变关系类型", kind, profile.kind)
            }
        }
    }

    @Test
    fun `gender is just a label in prompt and does not gate relation`() {
        val text = RelationCodec.describeForPrompt(
            RelationProfile(RelationKind.BESTIE, 50, companionGender = "MALE"),
        )
        assertTrue("要告诉模型角色性别", text.contains("男"))
        assertTrue("关系称谓照常出现", text.contains("闺蜜"))
    }

    @Test
    fun `user gender picks the right pronoun`() {
        val male = RelationCodec.describeForPrompt(RelationProfile(userGender = "MALE"))
        assertTrue(male.contains("他"))
        val female = RelationCodec.describeForPrompt(RelationProfile(userGender = "FEMALE"))
        assertTrue(female.contains("她"))
        val secret = RelationCodec.describeForPrompt(RelationProfile(userGender = "SECRET"))
        assertTrue(secret.contains("TA"))
        val custom = RelationCodec.describeForPrompt(RelationProfile(userGender = "CUSTOM:非二元"))
        assertTrue(custom.contains("非二元"))
    }

    @Test
    fun `unspecified gender adds no line`() {
        val text = RelationCodec.describeForPrompt(RelationProfile(RelationKind.FRIEND, 40))
        assertFalse("没指定性别就不该写性别行", text.contains("你的性别是"))
    }

    @Test
    fun `gender round trips through personality json`() {
        val profile = RelationProfile(
            RelationKind.LOVER, 80, "设定", companionGender = "FEMALE", userGender = "MALE",
        )
        val json = RelationCodec.write("{}", profile)
        val back = RelationCodec.read(json)
        assertEquals("FEMALE", back.companionGender)
        assertEquals("MALE", back.userGender)
    }

    @Test
    fun `blank gender is removed on write`() {
        val json = RelationCodec.write(
            """{"companionGender":"MALE"}""",
            RelationProfile(companionGender = ""),
        )
        assertFalse("清空性别后不该还留着旧值", json.contains("MALE"))
    }

    @Test
    fun `legacy data infers gender from avatar`() {
        assertEquals(Gender.MALE, Gender.fromAvatar("m2"))
        assertEquals(Gender.FEMALE, Gender.fromAvatar("f1"))
        // 猜不出来就是「秘密」——不替用户假定一个性别
        assertEquals(Gender.SECRET, Gender.fromAvatar(null))
        // 老的数字下标不猜性别，交给用户自己设
        assertEquals(Gender.SECRET, Gender.fromAvatar("2"))
    }

    // ---------------------------------------------------------------- 四个选项

    @Test
    fun `default gender is secret`() {
        // 没设过 = 不想说：这两种在行为上是同一件事，都不该被模型替用户假定性别
        assertEquals(Gender.SECRET, Gender.fromKey(null))
        assertEquals(Gender.SECRET, Gender.fromKey(""))
        assertEquals(Gender.SECRET, Gender.fromKey("OTHER"))
        assertEquals(Gender.SECRET, Gender.fromKey("随便写的东西"))
    }

    @Test
    fun `custom gender round trips through storage`() {
        val stored = Gender.encode(Gender.CUSTOM, " 非二元 ")
        assertEquals("CUSTOM:非二元", stored)
        assertEquals(Gender.CUSTOM, Gender.fromKey(stored))
        assertEquals("非二元", Gender.customText(stored))
        // 芯片上显示的是用户自己写的字，而不是「自定义」三个字
        assertEquals("非二元", Gender.labelOf(stored))
    }

    @Test
    fun `non custom gender stores its enum name`() {
        assertEquals("MALE", Gender.encode(Gender.MALE, "随便填"))
        assertEquals("SECRET", Gender.encode(Gender.SECRET, ""))
    }

    @Test
    fun `custom gender is cut to the prompt budget`() {
        val long = "很".repeat(Gender.CUSTOM_MAX + 5)
        assertEquals(Gender.CUSTOM_MAX, Gender.customText(Gender.customKey(long)).length)
    }

    @Test
    fun `secret gender tells the model not to guess`() {
        val text = RelationCodec.describeForPrompt(RelationProfile(userGender = "SECRET"))
        assertTrue("秘密必须要求模型不要猜", text.contains("不要猜测"))
        assertTrue(text.contains("TA"))
    }

    @Test
    fun `custom gender words reach the prompt`() {
        val text = RelationCodec.describeForPrompt(RelationProfile(companionGender = "CUSTOM:非二元"))
        assertTrue("自定义性别要原样告诉模型", text.contains("非二元"))
    }

    // ---------------------------------------------------------------- 头像预设

    @Test
    fun `presets cover male female and neutral`() {
        val genders = AvatarPresets.all.map { it.gender }.toSet()
        assertTrue("缺少偏男性头像", Gender.MALE in genders)
        assertTrue("缺少偏女性头像", Gender.FEMALE in genders)
        assertTrue("缺少中性头像（gender 为 null 的那组）", null in genders)
    }

    @Test
    fun `male presets exist and are selectable regardless of gender`() {
        val males = AvatarPresets.all.filter { it.gender == Gender.MALE }
        assertTrue("至少要有一批男性头像", males.size >= 2)
        // 任何性别都能选到这套图（forGender 只是「推荐」，不是「限制」）
        for (p in males) {
            assertNotNull("菜单里必须能找到 ${p.key}", AvatarPresets.byKey(p.key))
        }
    }

    @Test
    fun `old numeric index falls back instead of going blank`() {
        // 插画头像已删除，老数据里的 "0".."3" 必须回落到按 id 取模，不能变成空白
        for (i in 0..3) {
            val res = AvatarPresets.resolve(companionId = 7, avatarRef = i.toString())
            assertTrue("老下标 $i 解析成空头像了", res != 0)
            assertEquals(
                "老下标 $i 应回落到按 id 取模",
                AvatarPresets.forCompanion(7),
                res,
            )
        }
    }

    @Test
    fun `presets are all png illustrations with semantic keys`() {
        // 头像全部是 PNG 插画，用语义 key（m1/m2/f1/f2/bunny），老的数字下标查不到
        assertNull("数字下标不该还能查到预设", AvatarPresets.byKey("0"))
        assertNull(AvatarPresets.byKey("3"))
        // 2 男 + 2 女 + 1 兔子
        assertEquals("应为 5 张预设头像", 5, AvatarPresets.all.size)
        assertNotNull(AvatarPresets.byKey("m1"))
        assertNotNull(AvatarPresets.byKey("m2"))
        assertNotNull(AvatarPresets.byKey("f1"))
        assertNotNull(AvatarPresets.byKey("f2"))
        assertNotNull(AvatarPresets.byKey("bunny"))
        // 被移除的矢量头像 key 不该还在
        assertNull(AvatarPresets.byKey("m3"))
        assertNull(AvatarPresets.byKey("f4"))
        assertNull(AvatarPresets.byKey("n1"))
    }

    @Test
    fun `new key resolves to its preset`() {
        val preset = AvatarPresets.all.first { it.key == "m1" }
        assertEquals(preset.res, AvatarPresets.resolve(1, "m1"))
    }

    @Test
    fun `unknown ref falls back by companion id`() {
        val res = AvatarPresets.resolve(companionId = 5, avatarRef = "不存在的key")
        assertEquals(AvatarPresets.forCompanion(5), res)
    }

    @Test
    fun `forGender recommends but does not exclude`() {
        val male = AvatarPresets.forGender(Gender.MALE)
        val female = AvatarPresets.forGender(Gender.FEMALE)
        assertTrue("男性推荐里要有男性头像", male.any { it.gender == Gender.MALE })
        assertTrue("女性推荐里要有女性头像", female.any { it.gender == Gender.FEMALE })
        // 两组不应完全相同——否则「按性别挑」就失去意义
        assertFalse(male.map { it.key } == female.map { it.key })
    }

    @Test
    fun `custom and secret show only avatar_2 avatar_3 and bunny`() {
        val expected = listOf(com.rabbitc.aicompanion.R.drawable.avatar_2,
            com.rabbitc.aicompanion.R.drawable.avatar_3,
            com.rabbitc.aicompanion.R.drawable.avatar_user)
        for (g in listOf(Gender.CUSTOM, Gender.SECRET)) {
            assertEquals(expected, AvatarPresets.forGender(g).map { it.res })
        }
    }

    @Test
    fun `byKey returns null for unknown`() {
        assertNull(AvatarPresets.byKey("zzz"))
        assertNull(AvatarPresets.byKey(null))
    }
}
