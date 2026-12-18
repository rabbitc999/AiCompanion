package com.rabbitc.aicompanion.core.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 依赖声明与版本兼容校验（纯函数），不涉及 Android / 数据库。 */
class PluginDependencyTest {

    @Test
    fun `语义化版本比较`() {
        assertTrue(versionAtLeast("1.10.0", "1.9.0"))
        assertTrue(versionAtLeast("2.0.0", "1.99.99"))
        assertTrue(versionAtLeast("1.2", "1.2.0"))
        assertTrue(versionAtLeast("v1.3.0", "1.2.9"))
        assertTrue(versionAtLeast("1.2.0-beta", "1.2.0"))
        assertTrue(versionAtLeast("1.0.0", "")) // 空要求 = 不限
        assertFalse(versionAtLeast("1.9.0", "1.10.0"))
        assertFalse(versionAtLeast("garbage", "1.0.0"))
    }

    @Test
    fun `api兼容区间缺省不限`() {
        val plain = PluginManifest(id = "x", name = "X") // min=max=0
        assertTrue(plain.apiCompatible(1))
        assertTrue(plain.apiCompatible(99))

        val bounded = PluginManifest(
            id = "y", name = "Y", apiVersionMin = 2, apiVersionMax = 3,
        )
        assertFalse("宿主1不在[2,3]", bounded.apiCompatible(1))
        assertTrue(bounded.apiCompatible(2))
        assertTrue(bounded.apiCompatible(3))
        assertFalse(bounded.apiCompatible(4))
    }

    @Test
    fun `依赖声明解析与版本满足`() {
        val manifest = PluginManifest.parse(
            """{"id":"a","name":"A","apiVersionMax":2,"dependsOn":[{"id":"base","minVersion":"1.2.0"}]}""",
        )
        assertTrue(manifest.dependsOn.size == 1)
        assertTrue(manifest.dependsOn[0].id == "base")
        assertTrue(manifest.dependsOn[0].minVersion == "1.2.0")
        assertTrue(manifest.apiCompatible(1))
        assertFalse(manifest.apiCompatible(3))
        // 依赖版本满足判定
        assertTrue(versionAtLeast("1.5.0", manifest.dependsOn[0].minVersion))
        assertFalse(versionAtLeast("1.1.0", manifest.dependsOn[0].minVersion))
    }
}
