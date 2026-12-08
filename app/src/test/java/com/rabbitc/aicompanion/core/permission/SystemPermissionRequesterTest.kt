package com.rabbitc.aicompanion.core.permission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 插件 manifest 权限到 Android 危险权限的映射：纯 JVM 可测。 */
class SystemPermissionRequesterTest {

    @Test
    fun `location maps to fine location permission`() {
        assertEquals(
            "android.permission.ACCESS_FINE_LOCATION",
            SystemPermissionRequester.androidPermissionFor("location"),
        )
    }

    @Test
    fun `non-dangerous plugin permissions need no system prompt`() {
        listOf("secret", "storage", "launch_app", "open_uri:weixin", "network:example.com", "system:web_search")
            .forEach { assertNull("$it should not trigger a system permission dialog",
                SystemPermissionRequester.androidPermissionFor(it)) }
    }
}
