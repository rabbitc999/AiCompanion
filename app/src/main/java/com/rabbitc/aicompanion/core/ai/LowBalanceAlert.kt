package com.rabbitc.aicompanion.core.ai

/**
 * 低余额提醒的纯口径：余额比较、在用服务归属、温暖文案。
 *
 * 这里不放网络 / 数据库，全是纯函数，方便 JVM 单测把「0.10 元这条线」和文案锁死。
 * 真正的查余额与发提醒在 [LowBalanceWatcher] / UI 层。
 */
object LowBalanceAlert {

    /** 低于这个数（元）就提醒；正好 0.10 不算低。 */
    const val LOW_THRESHOLD_YUAN = 0.10

    /** 只在这里描述机器人的绑定关系，避免纯逻辑层依赖 Room 实体。 */
    data class BoundBot(val id: Long, val boundProviderId: Long)

    /**
     * 从余额信息里取可比较的人民币金额。
     *
     * 只看 CNY 或空币种（自建中转常常不给 currency）——美元等外币不去比，
     * 免得把「余额 0.08 美元」误判成要见底。账户不可用 / 解析不出来都返回 null，
     * 调用方按「不提醒」处理，宁可漏报也别拿不准的数字吓人。
     */
    fun cnyBalance(info: BalanceInfo): Double? {
        if (!info.available) return null
        val item = info.items.firstOrNull {
            it.currency.isBlank() || it.currency.equals("CNY", ignoreCase = true)
        } ?: return null
        return item.total.toDoubleOrNull()
    }

    /** 是否低于告警线；余额拿不到时一律不提醒。 */
    fun isLow(info: BalanceInfo): Boolean {
        val yuan = cnyBalance(info) ?: return false
        return yuan < LOW_THRESHOLD_YUAN
    }

    /**
     * 每个在用服务被哪些机器人占用：绑定了具体服务就用它，没绑定（id=0）就走默认服务。
     * 群成员本质也是机器人，所以这里覆盖全部机器人即可，不用单独查群表。
     */
    fun inUseProviders(bots: List<BoundBot>, defaultProviderId: Long): Map<Long, List<Long>> {
        val result = LinkedHashMap<Long, MutableList<Long>>()
        for (bot in bots) {
            val providerId = if (bot.boundProviderId > 0) bot.boundProviderId else defaultProviderId
            if (providerId <= 0) continue
            result.getOrPut(providerId) { mutableListOf() }.add(bot.id)
        }
        return result
    }

    /**
     * 温暖提醒文案：说清楚「谁的口粮快没了 + 可能回不动 + 记得投喂」，
     * 语气是身边人提醒，不写「错误 / 警告 / 请充值」这种冷冰冰的话。
     *
     * [balanceYuan] 传进来会在文案里点出具体金额，比空泛地说「余额不足」更让人有数。
     */
    fun warmMessage(companionNames: List<String>, balanceYuan: Double? = null): String {
        val names = companionNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val who = if (names.isEmpty()) {
            "常用的 AI"
        } else {
            val shown = names.take(3).joinToString("、") { "「$it」" }
            if (names.size > 3) "$shown 等" else shown
        }
        val pronoun = if (names.size > 1) "Ta们" else "Ta"
        val amount = balanceYuan?.let { "（余额只剩 ¥${"%.2f".format(it)}）" }.orEmpty()
        return "$who 的 AI 口粮快见底啦$amount，${pronoun}可能没法好好回你消息了。" +
            "方便的话，记得投喂一点哦～"
    }
}
