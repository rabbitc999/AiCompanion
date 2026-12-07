package com.rabbitc.aicompanion.core.companion

import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalitySlidersTest {

    @Test
    fun `old dominance and obedience merge to max y minus x`() {
        val merged = PersonalitySliders.normalize(
            mapOf("支配倾向" to 30, "服从倾向" to 75, "主动程度" to 50),
        )
        assertFalse("支配倾向" in merged)
        assertEquals(45, merged["服从倾向"])
        assertEquals(50, merged["主动程度"])
    }

    @Test
    fun `merge never goes below zero`() {
        val merged = PersonalitySliders.normalize(
            mapOf("支配倾向" to 80, "服从倾向" to 20),
        )
        assertEquals(0, merged["服从倾向"])
    }

    @Test
    fun `parsePersonality hides deprecated dominance`() {
        val p = PromptAssembler.parsePersonality(
            """{"sliders":{"支配倾向":20,"服从倾向":60}}""",
        )
        assertFalse("支配倾向" in p.sliders)
        assertEquals(40, p.sliders["服从倾向"])
    }

    @Test
    fun `new data without dominance is unchanged`() {
        val sliders = mapOf("服从倾向" to 35, "主动程度" to 70)
        assertEquals(sliders, PersonalitySliders.normalize(sliders))
        assertTrue("服从倾向" in sliders)
    }
}
