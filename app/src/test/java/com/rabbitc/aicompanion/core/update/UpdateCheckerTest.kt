package com.rabbitc.aicompanion.core.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 更新检查：版本比较、进程级去重与跳过版本口径。 */
class UpdateCheckerTest {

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

    @Test
    fun `process checks update once per app process`() {
        // 开关关：不查；同一进程查过一次后，再进信息页不再重复查
        assertFalse(UpdateChecker.shouldCheckOnProcessStart(alreadyCheckedInProcess = false, enabled = false))
        assertTrue(UpdateChecker.shouldCheckOnProcessStart(alreadyCheckedInProcess = false, enabled = true))
        assertFalse(UpdateChecker.shouldCheckOnProcessStart(alreadyCheckedInProcess = true, enabled = true))
        assertFalse(UpdateChecker.shouldCheckOnProcessStart(alreadyCheckedInProcess = true, enabled = false))
    }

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
