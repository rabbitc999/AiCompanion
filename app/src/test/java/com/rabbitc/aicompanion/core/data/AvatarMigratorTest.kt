package com.rabbitc.aicompanion.core.data

import com.rabbitc.aicompanion.core.relation.RelationProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 头像迁移：按性别分组、随机但稳定、跳过用户图片、无性别按旧 key 推断。 */
class AvatarMigratorTest {

    private fun profile(gender: String?): String =
        """{"${RelationProfile.KEY_COMPANION_GENDER}":"$gender"}"""

    private fun noGenderProfile() = "{}"

    // ---------------------------------------------------------------- 按性别分组

    @Test
    fun `male ref maps only to male png`() {
        for (id in 1L..20L) {
            val got = AvatarMigrator.plan("m3", profile("MALE"), id)!!
            assertTrue("男性只能落到 m1/m2，实际 $got", got in setOf("m1", "m2"))
        }
    }

    @Test
    fun `female ref maps only to female png`() {
        for (id in 1L..20L) {
            val got = AvatarMigrator.plan("f2", profile("FEMALE"), id)!!
            assertTrue("女性只能落到 f1/f2，实际 $got", got in setOf("f1", "f2"))
        }
    }

    @Test
    fun `secret and custom map to neutral bunny`() {
        for (gender in listOf("SECRET", "CUSTOM:非二元")) {
            val got = AvatarMigrator.plan("m1", profile(gender), 5L)!!
            assertEquals("不替角色假定性别，统一给兔子", "bunny", got)
        }
    }

    // ---------------------------------------------------------------- 性别来源

    @Test
    fun `profile gender wins over old key prefix`() {
        // 旧头像 key 是 m1（男），但档案明确写了女：以档案为准
        val got = AvatarMigrator.plan("m1", profile("FEMALE"), 3L)!!
        assertTrue(got in setOf("f1", "f2"))
    }

    @Test
    fun `no gender in profile falls back to old key prefix`() {
        assertTrue(AvatarMigrator.plan("m4", noGenderProfile(), 1L)!! in setOf("m1", "m2"))
        assertTrue(AvatarMigrator.plan("f3", noGenderProfile(), 1L)!! in setOf("f1", "f2"))
        // 中性 / 数字下标前缀猜不出 gender
        assertEquals("bunny", AvatarMigrator.plan("n1", noGenderProfile(), 1L))
        assertEquals("bunny", AvatarMigrator.plan("2", noGenderProfile(), 1L))
        assertEquals("bunny", AvatarMigrator.plan("", noGenderProfile(), 1L))
    }

    @Test
    fun `malformed json does not crash`() {
        val got = AvatarMigrator.plan("f1", "{坏掉的 json", 1L)!!
        assertTrue(got in setOf("f1", "f2"))
    }

    // ---------------------------------------------------------------- 随机但稳定

    @Test
    fun `same id gives same result`() {
        val a = AvatarMigrator.plan("m1", profile("MALE"), 42L)
        val b = AvatarMigrator.plan("m1", profile("MALE"), 42L)
        assertEquals("同一角色迁移必须稳定（幂等）", a, b)
    }

    @Test
    fun `different ids spread across the pool`() {
        val picks = (1L..40L).map { AvatarMigrator.plan("m1", profile("MALE"), it) }.toSet()
        assertEquals("不能所有人挤成同一张", setOf("m1", "m2"), picks)
    }

    // ---------------------------------------------------------------- 用户图片

    @Test
    fun `user images are left alone`() {
        for (ref in listOf(
            "file:/data/user/0/app/files/avatars/c_1.png",
            "content://media/external/images/99",
            "/data/user/0/app/files/shared_avatars/shared_1.jpg",
        )) {
            assertNull("用户自己的图不能动：$ref", AvatarMigrator.plan(ref, profile("MALE"), 1L))
        }
    }
}
