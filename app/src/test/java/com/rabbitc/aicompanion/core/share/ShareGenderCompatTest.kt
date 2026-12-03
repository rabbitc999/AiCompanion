package com.rabbitc.aicompanion.core.share

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import com.rabbitc.aicompanion.core.relation.RelationProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分享包里带性别，且**向下兼容**。
 *
 * 两台设备版本不一致是常态（一台还没更新），所以：
 * - 新包发给旧设备：旧设备 `ignoreUnknownKeys` 会忽略 gender，不崩；
 * - 旧包发给新设备：`gender` 缺失必须是空串（默认值），不能解析失败。
 */
class ShareGenderCompatTest {

    @Test
    fun `shared companion carries gender`() {
        val json = RelationCodec.write("{}", RelationProfile(RelationKind.FRIEND, 50, "设定", "FEMALE"))
        val companion = CompanionEntity(id = 1, name = "小满", personalityJson = json)
        val shared = ShareCodec.toShared(companion)
        assertEquals("FEMALE", shared.gender)
    }

    @Test
    fun `gender survives encode decode`() {
        val shared = SharedCompanion(name = "小满", gender = "MALE")
        val back = ShareCodec.decode(ShareCodec.encode(SharePackage(companions = listOf(shared))))
        assertEquals("MALE", back.companions.first().gender)
    }

    @Test
    fun `old package without gender decodes to empty string`() {
        // 旧版本发的包没有 gender 字段
        val old = """{"version":1,"senderName":"旧设备","senderId":"x",
            "companions":[{"name":"老角色","personalityJson":"{}","relationshipStage":"初识",
            "avatarBase64":"","avatarExt":"jpg"}]}"""
        val pkg = ShareCodec.decode(old)
        assertEquals(1, pkg.companions.size)
        assertEquals("没有 gender 字段时应为空串", "", pkg.companions.first().gender)
    }

    @Test
    fun `old package without gender is still valid`() {
        val old = """{"version":1,"companions":[{"name":"老角色"}]}"""
        assertFalse(ShareCodec.decode(old).isEmpty)
    }

    @Test
    fun `new package with gender is readable by model`() {
        val pkg = SharePackage(companions = listOf(SharedCompanion(name = "新角色", gender = "OTHER")))
        val text = ShareCodec.encode(pkg)
        assertTrue(text.contains("OTHER"))
        assertEquals("OTHER", ShareCodec.decode(text).companions.first().gender)
    }

    @Test
    fun `group members also carry gender`() {
        val m = SharedMember(name = "阿砚", gender = "MALE")
        val pkg = SharePackage(groups = listOf(SharedGroup(title = "群", members = listOf(m))))
        val back = ShareCodec.decode(ShareCodec.encode(pkg))
        assertEquals("MALE", back.groups.first().members.first().gender)
    }

    @Test
    fun `gender field does not break the no-key guarantee`() {
        // 加了性别字段之后，包结构里仍然不许出现服务绑定
        val shared = ShareCodec.toShared(
            CompanionEntity(name = "测试", personalityJson = """{"companionGender":"MALE"}"""),
        )
        val json = ShareCodec.encode(SharePackage(companions = listOf(shared)))
        assertFalse(json.contains("provider", ignoreCase = true))
        assertFalse(json.contains("boundProviderId"))
    }
}
