package com.rabbitc.aicompanion.core.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLaunchTriggerTest {

    @Test
    fun `explicit app opening requests are recognized`() {
        assertTrue(AppLaunchTrigger.matches("打开微信"))
        assertTrue(AppLaunchTrigger.matches("帮我打开支付宝付款"))
        assertTrue(AppLaunchTrigger.matches("用高德导航去天安门"))
        assertTrue(AppLaunchTrigger.matches("启动 B站"))
        assertTrue(AppLaunchTrigger.matches("跳到QQ"))
        assertTrue(AppLaunchTrigger.matches("打开weixin"))
    }

    @Test
    fun `talking about an app without open intent does not trigger`() {
        assertFalse(AppLaunchTrigger.matches("微信支付怎么用"))
        assertFalse(AppLaunchTrigger.matches("高德好用吗"))
        assertFalse(AppLaunchTrigger.matches("我昨天装了支付宝"))
        assertFalse(AppLaunchTrigger.matches("打开灯"))
        assertFalse(AppLaunchTrigger.matches(""))
    }
}
