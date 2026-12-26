package com.rabbitc.aicompanion.core.mood

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppraisalTest {

    @Test
    fun `明确道歉算哄`() {
        assertTrue(Appraisal.isSoothing("对不起，我刚才不该那样说"))
        assertTrue(Appraisal.isSoothing("别不理我，我很担心你"))
    }

    @Test
    fun `明确伤害算伤害`() {
        assertTrue(Appraisal.isHurtful("你根本不在乎我，随你便"))
        assertTrue(Appraisal.isHurtful("烦死了，闭嘴"))
    }

    @Test
    fun `模糊输入一律中性`() {
        assertFalse(Appraisal.isSoothing("今天天气不错"))
        assertFalse(Appraisal.isHurtful("我们周末去哪儿"))
    }
}
