package com.rabbitc.aicompanion.core.memory

import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates
import com.rabbitc.aicompanion.core.summary.TokenEstimator

/**
 * 发消息时随 prompt 一起带上的上下文 Token 预览：聊天摘要 + 军师常驻背景资料。
 *
 * 长期记忆 / 灵魂画像已删除，不再有候选筛选，也不再传空列表占位；这里按整段摘要估算，
 * 和真正注入时的口径一致（说明头的量级很小，不计入避免虚高）。
 * 军师常驻背景资料走 `PromptAssembler.buildVolatileContext` 的 `advisor_profile.tmpl` 渲染，
 * 因此这里也按同一模板渲染后估算，保证预览与实际注入一致。
 * 纯函数、不查库、不调模型，ViewModel 读库后可随时重算。
 */
object PreviewTokenCounter {

    // ---- 分项统计：新增字段带默认值，保持既有调用方与断言向后兼容 ----

    /**
     * 附加 Token 分项。
     *
     * @param summary 滚动摘要估算值
     * @param advisorProfile 军师常驻背景资料（含模板说明头）估算值；非军师为 0
     */
    data class Breakdown(val summary: Int = 0, val advisorProfile: Int = 0) {
        /** 本条消息额外附带的 Token 合计。 */
        val total: Int get() = summary + advisorProfile
        val hasAny: Boolean get() = total > 0
    }

    // ---- 估算入口：只统计真正会进动态区的内容 ----

    /**
     * 按实际注入口径估算附加 Token。
     *
     * @param summary 滚动摘要；没有摘要时传空串
     * @param advisorProfile 军师常驻背景资料原文；非军师或没填时传空串（不计入）
     * @return [Breakdown] 分项与合计
     */
    fun count(summary: String = "", advisorProfile: String = ""): Breakdown {
        val summaryTokens = if (summary.isBlank()) 0 else TokenEstimator.count(summary)
        // 用同一份模板渲染后再估算：说明头是每轮常驻的，漏算会低估军师的实际开销。
        val profileTokens = if (advisorProfile.isBlank()) {
            0
        } else {
            val rendered = "\n" + PromptTemplates.render(
                "advisor_profile",
                mapOf("advisor_profile" to advisorProfile.trim()),
            )
            TokenEstimator.count(rendered)
        }
        return Breakdown(summary = summaryTokens, advisorProfile = profileTokens)
    }
}
