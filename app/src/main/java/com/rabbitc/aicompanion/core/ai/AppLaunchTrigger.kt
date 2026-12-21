package com.rabbitc.aicompanion.core.ai

/**
 * 应用跳转的显式触发词。
 *
 * 只认「打开 / 启动 / 跳到 + 明确应用名」「用某应用导航/付款/扫码」这类明确指令，
 * 不认「微信支付怎么用」「高德好用吗」这种只是聊应用的话题。
 * 内置 app-launcher 插件已删除；这个触发器保留为可复用判定工具，宿主 launch_app 接口仍供自定义插件使用。
 */
object AppLaunchTrigger {

    private val VERBS = listOf(
        "打开", "开启", "启动", "跳到", "跳转到", "切到", "转到", "拉起",
    )
    private val APPS = listOf(
        "微信", "weixin", "wechat", "支付宝", "alipay", "高德", "amap",
        "百度地图", "baidu", "QQ", "抖音", "哔哩哔哩", "b站", "bilibili",
        "淘宝", "京东", "网易云", "美团", "扫码",
    )

    /** 只用「用」字还不够——「用某应用导航/付款/扫码」才算跳转意图。 */
    private val USE_INTENTS = listOf("导航", "付款", "支付", "扫码", "打车")

    /**
     * matches。
     * @param text 文本
     */
    fun matches(text: String): Boolean {
        val normalized = text.replace(Regex("\\s+"), "").lowercase()
        if (normalized.isBlank()) return false
        // 「微信支付怎么用」是在聊应用，不是要打开它。
        if (normalized.contains("怎么用") || normalized.contains("如何用")) return false
        val hasApp = APPS.any { normalized.contains(it.lowercase()) }
        if (!hasApp) return false
        if (VERBS.any(normalized::contains)) return true
        return normalized.contains("用") && USE_INTENTS.any(normalized::contains)
    }
}
