package com.rabbitc.aicompanion.core.backup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 备份导入的二次确认策略。
 *
 * 「覆盖全部」会先清空本机数据，必须再确认一次；合并 / 新建副本不动现有数据，
 * 不叠加弹窗。这条规则由 UI 直接消费，单测钉死避免哪天改策略时漏掉确认。
 */
class ImportConfirmTest {

    @Test
    fun `覆盖全部需要二次确认`() {
        assertTrue(ImportStrategy.requiresConfirm(ImportStrategy.OVERWRITE))
    }

    @Test
    fun `合并与新建副本不需要二次确认`() {
        assertFalse(ImportStrategy.requiresConfirm(ImportStrategy.MERGE))
        assertFalse(ImportStrategy.requiresConfirm(ImportStrategy.COPY))
    }
}
