package com.rabbitc.aicompanion.ui.companion

/**
 * 根据性格标签生成示例回复（本地模板，不消耗 AI 额度）。
 * 创建 / 编辑角色时用于人格预览，让用户马上感知设定带来的说话差别。
 */
fun sampleReply(styles: List<String>, expressions: List<String>): String {
    val parts = mutableListOf<String>()
    if ("傲娇" in styles) parts.add("哼、才、才不是特意在这里等你的呢！只是刚好路过而已…")
    if ("温柔" in styles) parts.add("今天辛苦啦，想不想喝杯热茶？我在呢。")
    if ("毒舌" in styles) parts.add("就你这操作水平，我真是叹为观止——当然是反义词。")
    if ("黏人" in styles) parts.add("你去哪儿了呀？我等了好久好久，快陪我说话！")
    if ("高冷" in styles) parts.add("……嗯。今天想说什么？")
    if ("活泼" in styles) parts.add("哇你终于来啦！今天有没有想我呀？")
    if ("神秘" in styles) parts.add("你猜，我今晚梦见了什么？…不告诉你。")
    if ("撒娇" in styles) parts.add("呜呜，今天有点不开心，需要抱抱才能好起来~")
    if ("贫嘴" in styles) parts.add("你要是不理我，我就把你的黑历史编成rap。")
    if ("理性" in styles) parts.add("今天过得怎么样？说说看，我们一件一件理清楚。")
    if (parts.isEmpty()) parts.add("我在呢，今天想聊点什么？")
    val tail = if ("使用表情" in expressions || "轻松玩笑" in expressions) " (๑•̀ㅂ•́)و✧" else ""
    return parts.take(2).joinToString(" ") + tail
}
