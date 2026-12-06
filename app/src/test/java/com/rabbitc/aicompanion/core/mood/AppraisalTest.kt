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

    @Test
    fun `沉默时正在输入不该出现`() {
        val state = MoodState(
            at = 0, v = -0.7, a = 0.8, tension = 0.9, why = "不在乎", cause = "对方",
            silence = SilenceState(
                active = true, startedAt = 0, endsAt = 600_000,
                sootheCount = 0, severity = 0.8, recovering = false,
            ),
        )
        assertTrue(SilenceController.isSilent(state, enabled = true))
        assertFalse(SilenceController.isSilent(state, enabled = false)) // 默认关
    }
}
