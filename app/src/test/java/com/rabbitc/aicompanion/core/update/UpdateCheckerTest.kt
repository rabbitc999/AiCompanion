package com.rabbitc.aicompanion.core.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 更新检查的纯函数口径：版本比较、进程级去重与跳过版本。
 *
 * 这里只钉死不依赖 Android Framework 的判定逻辑；网络请求与弹窗需要真机或
 * Instrumented 测试，不塞进 JVM 单测里拖慢门禁。
 */
class UpdateCheckerTest {

    /**
     * 版本比较只认数字段：前缀 v 与后缀被忽略，段数不等按 0 补齐；
     * 解析不出数字时当作「不新」，避免 tag 命名变化导致反复弹窗。
     */
    @Test
    fun `version comparison ignores prefix and trailing parts`() {
        assertTrue(UpdateChecker.isNewer("v1.9.4", "1.9.3"))
        assertTrue(UpdateChecker.isNewer("1.9.4", "1.9.3"))
        assertTrue(UpdateChecker.isNewer("v1.10.0", "v1.9.9"))
        assertFalse(UpdateChecker.isNewer("v1.9.3", "v1.9.3"))
        assertFalse(UpdateChecker.isNewer("v1.9.3", "v1.9.4"))
        assertFalse(UpdateChecker.isNewer("abc", "1.0.0"))
        assertFalse(UpdateChecker.isNewer(null, "1.0.0"))
    }

    /**
     * 每个应用进程只查一次：底部导航切回信息页会重建 MainActivity，
     * 不能因为开关还开着就重新请求；进程被系统杀掉后标记复位才会再查。
     */
    @Test
    fun `process checks update once per app process`() {
        // 开关关：不查；同一进程查过一次后，再进信息页不再重复查
        assertFalse(UpdateChecker.shouldCheckOnProcessStart(alreadyCheckedInProcess = false, enabled = false))
        assertTrue(UpdateChecker.shouldCheckOnProcessStart(alreadyCheckedInProcess = false, enabled = true))
        assertFalse(UpdateChecker.shouldCheckOnProcessStart(alreadyCheckedInProcess = true, enabled = true))
        assertFalse(UpdateChecker.shouldCheckOnProcessStart(alreadyCheckedInProcess = true, enabled = false))
    }

    /**
     * 弹窗只取决于开关与「跳过此版本」：跳过仅屏蔽同一版本，
     * 发布更高版本仍提醒；「关闭」不落偏好，下次进程启动照常提醒。
     */
    @Test
    fun `launch prompt depends on switch and skipped version only`() {
        // 开关关：永远不弹
        assertFalse(UpdateChecker.shouldPromptOnLaunch(false, null, "v1.9.5"))
        // 开关开、没跳过：进程首次启动时弹
        assertTrue(UpdateChecker.shouldPromptOnLaunch(true, null, "v1.9.5"))
        assertTrue(UpdateChecker.shouldPromptOnLaunch(true, "v1.9.4", "v1.9.5"))
        // 跳过只屏蔽同一版本，出现更高版本仍提醒
        assertFalse(UpdateChecker.shouldPromptOnLaunch(true, "v1.9.5", "v1.9.5"))
        assertTrue(UpdateChecker.shouldPromptOnLaunch(true, "v1.9.5", "v1.9.6"))
    }
}
