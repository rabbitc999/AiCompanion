package com.rabbitc.aicompanion.core.group

import com.rabbitc.aicompanion.core.ai.AiException
import com.rabbitc.aicompanion.core.ai.AiFailurePolicy
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * 群聊编排循环（整个功能的心脏）。
 *
 * 纯 Kotlin、不碰 Android UI：输入是「会话 id + 人类这轮点到了谁」，输出是 `Flow<GroupEvent>`。
 * [GroupStore] / [GroupProvider] / [GroupGenerator] 都是接口，所以 JVM 单测里用假实现就能把
 * 三道闸、强制回复、插话这些逻辑全跑一遍；debug 包的「群聊试跑」页也直接用它。
 *
 * 一回合 = 用户在群里发了一句之后，群里自己接着聊的一段。循环：
 * ```
 * 选下一位（被 @ 的优先 → 严格轮流 → 谁没说过谁说）
 *   → 流式播他的回答（同一时刻只有一个气泡在刷新）
 *   → 说得好：落库、`next` 抢话、重置连说计数 → 继续
 *   → 沉默：换下一位；连说、复读、互刷都会被挤到队尾 → 每人轮流都轮不到才算真沉默
 * 全队真沉默 → 强制点名一次；再沉默就收线
 * 停下的那一刻：轮数 / 预算 / 墙钟 / 插话 任一触发 → 落一条 system 说明原因
 * ```
 *
 * 硬性约束（改之前先读 AGENTS.md §11）：
 * - **同一时刻只允许一个气泡在流式刷新**：[activeStreaming] 全局记录；
 * - 单次请求 25 秒硬超时 = 沉默（不重试整轮）；整轮 90 秒墙钟上限；
 * - 预算闸：**每次发言只花一次调用**（不再「预取一次 + 开播一次」，实测 3 人 × 3 次只够说 3 条）；
 * - 所有 `insert message` 走 [writeMutex]；
 * - 停下时必须落一条 system 消息说明原因。
 */
class GroupOrchestrator(
    private val store: GroupStore,
    private val providers: GroupProvider,
    private val generator: GroupGenerator,
    private val limits: GroupLimits = GroupLimits(),
    /**
     * 一轮结束时回调（会话 id、本轮机器人发言条数、最后一条成员发言）。
     * 群摘要滚动、离线推进发通知这类「收尾副作用」挂在这里，不用再单独跑一轮编排。
     */
    private val onRoundEnd: suspend (conversationId: Long, spoken: Int, last: MessageEntity?) -> Unit =
        { _, _, _ -> },
    /**
     * 把消息的 `attachmentIds` 还原成 data-url 列表，让群成员也能「看见」图。
     * 默认不解析（JVM 单测里没有文件系统）；UI 层注入真实现。
     */
    private val imageResolver: (String) -> List<String> = { emptyList() },
    /**
     * 用户昵称（设置页「我的信息」）。群成员叫用户时用这个，只进 prompt 的可变区。
     * 放最后是因为它只影响措辞，不影响编排逻辑。
     */
    private val userNickname: String = "",
    /**
     * 用户位置 / 天气：只进群成员 system 的可变区（见 [GroupPromptAssembler.buildSystemPrompt]）。
     * 由 [GroupChatEngine] 从宿主缓存读入；JVM 单测不传就是空串，保持原行为。
     */
    private val userLocation: String = "",
    private val weatherContext: String = "",
    /** 群聊插件工具桥接；不传则群聊不带工具（JVM 单测保持原行为）。 */
    private val pluginBridge: GroupToolBridge? = null,
) {

    /** 同一会话不允许两个循环并跑。 */
    private val mutex = Mutex()

    /** 落库串行：Room 在群聊这种高频并发写里一定会踩到，别指望它自己排队。 */
    private val writeMutex = Mutex()

    /** 会话 → 人类插话标记。 */
    private val interrupts = ConcurrentHashMap<Long, InterruptFlag>()

    /** 会话 → 正在跑的循环 Job。 */
    private val running = ConcurrentHashMap<Long, Job>()

    /** 成员 id → 冷却截止时间（429 / 网络错误才冷却）。 */
    private val cooldowns = ConcurrentHashMap<Long, Long>()

    /** 正在流式刷新的气泡：全局同一时刻最多一个，0 = 没有。 */
    @Volatile
    var activeStreaming: Long = NO_ONE
        private set

    fun isRunning(conversationId: Long): Boolean = running.containsKey(conversationId)

    /**
     * 开始新一轮编排（人类发言之后调用）。
     * 这个会话已经有循环在跑时（有人还在说话时人类又发了一句），先打断再重开。
     */
    fun start(session: GroupRun, mentioned: List<Long>): Flow<GroupEvent> = flow {
        val previous = running[session.conversationId]
        if (previous != null) {
            interrupts[session.conversationId]?.wake()
            previous.cancel()
            previous.join()
        }
        mutex.withLock {
            val job = currentCoroutineContext()[Job]
            if (job != null) running[session.conversationId] = job
            try {
                runRound(session, mentioned).collect { emit(it) }
            } finally {
                if (job != null && running[session.conversationId] === job) running.remove(session.conversationId)
                activeStreaming = NO_ONE
            }
        }
    }

    /** 暂停 / 终止：取消正在跑的循环，写一条 system 说明（别让用户以为卡住了）。 */
    suspend fun stop(conversationId: Long, reason: StopReason = StopReason.STOPPED_BY_USER) {
        val job = running[conversationId]
        interrupts[conversationId]?.wake()
        job?.cancel()
        job?.join()
        running.remove(conversationId)
        activeStreaming = NO_ONE
        appendSystem(conversationId, reason.label)
    }

    /** 人类插话信号：正在跑的循环在本轮收线。 */
    fun interrupt(conversationId: Long) {
        interrupts[conversationId]?.wake()
    }

    // ------------------------------------------------------------------ 循环本体

    private fun runRound(session: GroupRun, mentioned: List<Long>): Flow<GroupEvent> = flow {
        val conversation = store.conversation(session.conversationId) ?: run {
            emit(GroupEvent.Failed("会话不存在"))
            return@flow
        }
        val members = store.members(session.conversationId)
        val companions = store.companions(members.map { it.companionId })
        val speakers = members.mapNotNull { m ->
            val c = companions[m.companionId] ?: return@mapNotNull null
            Speaker(
                companionId = m.companionId,
                name = c.name,
                role = m.role,
                stance = GroupPromptAssembler.stanceOrDefault(m.stance, c.personalityJson),
            )
        }
        if (speakers.isEmpty()) {
            emit(GroupEvent.Failed("群里还没有成员"))
            return@flow
        }

        val round = Round(session, conversation, companions, members, speakers, mentioned)
        interrupts[session.conversationId] = round.flag
        round.indexHistory(store.history(session.conversationId, GroupPromptAssembler.HISTORY_LIMIT))

        /** 播一条：流式请求 → 落库 → 发事件。失败返回 null（当作沉默）。 */
        suspend fun speak(speaker: Speaker, force: Boolean, hint: String): MessageEntity? {
            val companion = companions[speaker.companionId] ?: return null
            val endpoint = try {
                providers.resolveEndpoint(speaker.companionId)
            } catch (e: AiException) {
                return null
            }
            emit(GroupEvent.Thinking(speaker.companionId, speaker.name))
            // 只有这一路是流式的：同一时刻最多一个气泡在刷新
            activeStreaming = speaker.companionId
            emit(GroupEvent.StreamingStart(speaker.companionId, speaker.name))
            var raw: String? = null
            var reply = GroupReply.EMPTY
            try {
                var toolRound = 0
                while (toolRound < MAX_TOOL_ROUNDS) {
                    toolRound++
                    val live = StringBuilder()
                    raw = round.ask(speaker, companion, endpoint, force, hint) { delta ->
                        live.append(delta)
                        val shown = GroupReply.streamPreview(live.toString())
                        if (shown.isNotBlank()) round.pending += GroupEvent.Delta(speaker.companionId, shown)
                    }
                    reply = GroupReply.parse(raw.orEmpty(), round.names.values)
                    if (reply.toolCalls.isEmpty() || pluginBridge == null) break
                    val outcome = pluginBridge.run(
                        conversationId = session.conversationId,
                        intents = reply.toolCalls,
                        history = round.history,
                        onBubble = { label, ok ->
                            emit(GroupEvent.ToolCall(speaker.companionId, speaker.name, label, ok))
                        },
                    )
                    if (outcome.directText != null) {
                        // 工具自带展示内容：直接作为这位成员的消息，不再回传 AI
                        val text = outcome.directText!!.take(GROUP_DIRECT_REPLY_CHARS)
                        val savedDirect = round.appendChat(speaker, text)
                        round.onSpoke(speaker.companionId, text)
                        emit(GroupEvent.Message(savedDirect))
                        return@speak savedDirect
                    }
                    if (!outcome.shouldContinue) break
                }
            } finally {
                activeStreaming = NO_ONE
            }
            round.pending.forEach { emit(it) }
            round.pending.clear()
            // 纯图 / 纯文件消息（text 空但带了图或文件）也算开口，不能被当成沉默丢掉。
            if (raw == null || !reply.speak ||
                (reply.text.isBlank() && reply.images.isEmpty() && reply.files.isEmpty())) {
                val deliveryFailure = round.lastDeliveryFailure
                if (deliveryFailure != null && deliveryFailure.first == speaker.companionId) {
                    // 请求失败（重生成后仍失败）：单独发一条带原因的说明，不落库、不中断回合。
                    emit(GroupEvent.DeliveryFailed(speaker.companionId, speaker.name, deliveryFailure.second))
                    round.lastDeliveryFailure = null
                } else {
                    emit(GroupEvent.Silent(speaker.companionId, reply.reason.ifBlank { "这一轮不想说" }))
                }
                return null
            }
            // 防互刷：和上一条几乎一样 → 不落库，换下一位
            if (round.similarToPrevious(reply.text)) {
                emit(GroupEvent.Silent(speaker.companionId, "在复读，换人说"))
                return null
            }
            // 图片转成 ```svg / ```html 围栏拼进正文：聊天页 RichContent 会把围栏渲染成图，
            // 历史注入也走同一份 content，群成员能「看见」别人发的图（和单聊同口径）。
            val body = buildString {
                append(reply.text.trim())
                reply.images.forEach { img ->
                    val fence = img.fence()
                    if (fence.isNotBlank()) {
                        if (isNotBlank()) append("\n\n")
                        append(fence)
                    }
                }
            }
            // 文本文件（公式 / 推导写成 md）落成本地附件，挂到这条群消息上；
            // 聊天页的 GroupChatAdapter 已按 attachmentIds 显示文件卡片，历史注入也读得到。
            val fileIds = store.saveFiles(reply.files)
            val saved = round.appendChat(speaker, body, fileIds)
            if (fileIds.isNotEmpty()) store.attachFilesToMessage(fileIds, saved.id)
            // 复读检测只用纯文字：图片 / 文件没有「字面重复」的概念，别让它们被误判成复读。
            round.onSpoke(speaker.companionId, reply.text)
            emit(GroupEvent.Message(saved))
            // 抢话权：next 命中的成员下一轮排最前
            val nextId = round.names.entries
                .firstOrNull { it.value.trim().equals(reply.next.trim(), ignoreCase = true) }?.key
            if (nextId != null && nextId != speaker.companionId) round.requestNext = nextId
            return saved
        }

        try {
            while (true) {
                val topGate = round.gate()
                if (topGate != null) {
                    emit(GroupEvent.RoundEnd(topGate))
                    break
                }

                // ------------------ 1. 选下一位 ------------------
                val queue = round.ordered(round.candidates())
                var target: Speaker? = null
                while (target == null) {
                    val next = queue.firstOrNull { !round.triedThisVerdict(it.companionId) }
                    if (next == null) {
                        // 两人打乒乓球、群里还有第三人，但第三人都沉默过 → 换不动了，收线，
                        // 别让这一对把 12 条全聊完（实测「机器人打架」的样子）。
                        // 只有 2 人的小群不套这条：他们本来就只能互相接。
                        val loop = round.currentPairLoop()
                        if (loop != null && queue.size > 2 &&
                            queue.none { it.companionId !in loop.toList() && !round.triedThisVerdict(it.companionId) }) {
                            emit(GroupEvent.RoundEnd(StopReason.LOOPING))
                            return@flow
                        }
                        // 在场的每位都被试过一次还都没开口 = 真的全员沉默
                        val forced = if (round.forcedUsed) null else round.forcePick(queue)
                        if (forced == null) {
                            emit(GroupEvent.RoundEnd(StopReason.ALL_SILENT))
                            return@flow
                        }
                        round.forcedUsed = true
                        emit(GroupEvent.Thinking(forced.companionId, forced.name))
                        val forcedOne = runCatching {
                            round.ask(
                                forced,
                                companions[forced.companionId] ?: return@flow,
                                providers.resolveEndpoint(forced.companionId),
                                force = true,
                                hint = FORCE_HINT,
                            )
                        }.getOrNull()
                        val text = GroupReply.parse(forcedOne.orEmpty(), round.names.values).text
                        // 兜底那一句也要进 history：否则下一轮「本回合开口次数」还是 0，
                        // 同一个人会被反复兜底（单测抓到过 [A, A]）
                        round.appendChat(forced, text.ifBlank { forcedFallback() })
                        round.onSpoke(forced.companionId, text.ifBlank { forcedFallback() })
                        emit(GroupEvent.Message(round.lastSpoken!!))
                        emit(GroupEvent.RoundEnd(StopReason.ALL_SILENT))
                        return@flow
                    }
                    // 轮流发言：这个人刚说过、而且别人还没接上 → 先让给别人（不算「试过」）
                    if (round.consecutiveCount(next.companionId) >= limits.maxConsecutivePerPerson) {
                        emit(GroupEvent.Silent(next.companionId, "同一人连说太多，换人"))
                        round.markTried(next.companionId)
                        continue
                    }
                    round.markTried(next.companionId)
                    target = next
                }

                // ------------------ 2. 说他那一句 ------------------
                val hint = round.conflictHint(target.companionId)
                val saved = speak(target, force = false, hint = hint)
                if (saved == null) {
                    // 沉默 / 限流 / 复读：换下一位，**不判整轮结束**——这点以前写反了，
                    // 害得一整轮常常只走 1 条就停。
                    // 已经开过口的人这一刻又沉默了：这一轮到此收线，别再用兜底文案替他说话
                    // （否则主持人会被「强制」反复拉回来，出现 [A, A]）
                    if (round.hasSpoken(target.companionId)) {
                        emit(GroupEvent.RoundEnd(StopReason.ALL_SILENT))
                        break
                    }
                    continue
                }

                // 预算用完：这一条说完就收线（别让用户在「明明还在聊」的时候觉得卡住）
                if (!round.canCall()) {
                    emit(GroupEvent.RoundEnd(StopReason.BUDGET))
                    break
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(GroupEvent.Failed(e.message ?: e.javaClass.simpleName))
        } finally {
            interrupts.remove(session.conversationId)
            activeStreaming = NO_ONE
            // 收尾副作用（群摘要滚动 / 后台推进发通知）；失败静默，绝不打断聊天
            runCatching { onRoundEnd(session.conversationId, round.turnIndex, round.lastSpoken) }
        }
    }

    /** 一回合的运行时状态。 */
    private inner class Round(
        private val session: GroupRun,
        private val conversation: ConversationEntity,
        private val companions: Map<Long, CompanionEntity>,
        private val members: List<GroupMemberEntity>,
        private val speakers: List<Speaker>,
        private val mentioned: List<Long>,
    ) {
        val flag = InterruptFlag()
        val names: Map<Long, String> = speakers.associate { it.companionId to it.name }
        val pending = mutableListOf<GroupEvent.Delta>()
        val toolCatalog: String = pluginBridge?.catalogText().orEmpty()

        /** 成员 id → 最近一次发言在 [history] 里的位置（越小越久没说过）。 */
        val lastSpokeAt = mutableMapOf<Long, Int>()
        private val startedAt = session.startedAt
        private val profile = GroupPromptAssembler.GroupProfile(
            title = conversation.title.ifBlank { "群聊" },
            topic = conversation.topic,
            summary = conversation.summary,
            members = members,
            names = names,
            setting = conversation.setting,
            // 成员性格标签：只取标签，**不带扮演资料**（每人几千字会把上下文挤爆）
            memberTags = companions.mapValues { (_, c) ->
                GroupPromptAssembler.memberTagsOf(c.personalityJson)
            },
        )

        var turnIndex = session.initialTurnIndex
        var calls = 0

        /** 本回合最后一条成员发言（收尾副作用要用：后台推进会拿它发通知）。 */
        var lastSpoken: MessageEntity? = null
        /** 内存历史：工具回填会临时加进去，但不落库、不进聊天列表。 */
        var history: MutableList<MessageEntity> = mutableListOf()
        private var previousText: String = ""
        private var consecutivePair = 1

        /** 每个成员在本回合「最近一次别人开口之后」连说了几句。 */
        private val consecutive = mutableMapOf<Long, Int>()

        /** 本回合的发言者顺序（真实落库的发言，失败 / 复读不算）。用于检测两人垄断。 */
        private val spokenIds = mutableListOf<Long>()

        /** 本回合已经试过、但没开口的人（避免同一个人被同一回合反复请求）。 */
        private val tried = mutableSetOf<Long>()

        /**
         * 最近一次「请求失败」的成员 id → 原因。由 [ask] 在自动重生成也失败时写入，
         * [speak] 读完立刻清空——失败当沉默照旧换人，这里只是把原因带出去给用户看。
         * 与「复读 / 主动沉默」区分开：那些是正常的群聊行为，不该显示成故障。
         */
        var lastDeliveryFailure: Pair<Long, String>? = null

        /** 成员 id → 本回合开口次数（决定这一轮谁先上）。 */
        private val spokenThisRound = mutableMapOf<Long, Int>()
        var forcedUsed = false

        /** `next` 抢话：下一轮优先问这位。 */
        var requestNext: Long? = null

        /** 预算闸：本回合模型调用上限 = 成员数 × [GroupLimits.callsPerMember]（至少 2）。 */
        val budgetLimit: Int = (speakers.size * limits.callsPerMember).coerceAtLeast(2)

        /** 每次请求前跑：插话优先，然后轮数、墙钟。预算在 [ask] 里单独卡。 */
        fun gate(): StopReason? {
            if (flag.woken) return StopReason.USER_INTERRUPT
            if (turnIndex >= conversation.maxRounds.coerceAtLeast(1)) return StopReason.MAX_ROUNDS
            if (System.currentTimeMillis() - startedAt > limits.wallClockMs) return StopReason.WALL_CLOCK
            return null
        }

        fun canCall(): Boolean = calls < budgetLimit

        fun indexHistory(h: List<MessageEntity>) {
            history = h.toMutableList()
            h.forEachIndexed { index, m -> if (m.senderId != 0L) lastSpokeAt[m.senderId] = index }
            previousText = h.lastOrNull { it.role == "assistant" }?.content.orEmpty()
        }

        /**
         * 这一刻谁可以开口。
         *
         * 除了「常驻成员」和「被 @ 的潜水成员」，还额外放开两种人：
         * - **被群友点名的人**：别人在正文里叫了它的名字（`next` 抢话也会命中这里），
         *   否则群里会出现「小满喊老周说两句，老周永远不接」——实测就是这样，整轮只有两个人对喷；
         * - **被点名的潜水成员**：同样要能接住。
         */
        fun candidates(): List<Speaker> = speakers.filter { s ->
            GroupRole.canSpeakSpontaneously(s.role) ||
                (s.companionId in mentioned && GroupRole.respondsToMention(s.role)) ||
                (GroupRole.respondsToMention(s.role) && calledOutNames.contains(s.name))
        }

        /** 最近几条发言里被叫到名字的人（群友互相点名）。 */
        private val calledOutNames: Set<String>
            get() {
                val recent = history.takeLast(CALLOUT_LOOKBACK).filter { it.role == "assistant" }
                return recent.mapNotNull { m ->
                    speakers.firstOrNull { sp -> sp.companionId != m.senderId && m.content.contains(sp.name) }?.name
                }.toSet()
            }

        /**
         * 严格轮流：`next` 抢话的人 → 连说太多的人往后 → 被 @ 的人（按 @ 顺序）→
         * 本回合开口次数少的 → 历史上说得少的 → 群角色权重。
         *
         * 用「本回合开口次数」而不是历史位置：同一回合里说过一次的人自然排到后面，
         * 于是 A→B→C→A 这样轮下去；以前按历史位置排，结果同一人会被反复排在最前（实测 A、B 轮流，
         * 第三个人从头到尾一句话都说不上）。
         *
         * 另外：两人打乒乓球达 [GroupLimits.pairLoopLimit] 次时，把这对整体压到最后，
         * 强制让第三个人插进来（如果还有第三人）。这是治理「一群机器人打架」的主闸。
         */
        fun ordered(candidates: List<Speaker>): List<Speaker> {
            val asked = mentioned.mapNotNull { id -> candidates.firstOrNull { it.companionId == id } }
            val loopingPair = currentPairLoop()
            return candidates.sortedWith(
                // 打乒乓球时，这一对让位给第三人（第三人排前，垄断者排后）。
                // 这一条必须排在 requestNext 之前：否则模型互相点名会把抢话权压过换人闸。
                compareBy<Speaker> { if (loopingPair != null && it.companionId in loopingPair.toList()) 1 else 0 }
                    .thenBy { if (requestNext == it.companionId) 0 else 1 }
                    .thenBy { consecutiveCount(it.companionId) }               // 刚说过的人往后
                    .thenBy { if (asked.contains(it)) asked.indexOf(it) else Int.MAX_VALUE } // 被 @ 的按 @ 顺序（没 @ 的排最后）
                    .thenBy { spokenThisRound[it.companionId] ?: 0 }           // 本回合说得少的先上
                    .thenBy { lastSpokeAt[it.companionId] ?: -1 }              // 再按历史上说得早晚
                    .thenBy { GroupRole.forcePriority(it.role) },
            )
        }

        /**
         * 本回合是否已被同一对垄断（A→B→A→B…）。
         *
         * 用发言者序列而不是只看上一条：只看上一条会在第三人偶尔插一句时漏判，
         * 而「一轮 12 条里 10 条是同一对」正是实测里打架的样子。
         */
        fun currentPairLoop(): Pair<Long, Long>? =
            alternatingPair(spokenIds, limits.pairLoopLimit.coerceAtLeast(2) * 2)

        fun markTried(id: Long) {
            tried += id
        }

        fun triedThisVerdict(id: Long): Boolean = id in tried

        /** 这个人本回合是否已经开口过。 */
        fun hasSpoken(id: Long): Boolean = (spokenThisRound[id] ?: 0) > 0

        /** 全员沉默兜底挑人：被 @ 的 > host > 最近最少发言的。 */
        fun forcePick(queue: List<Speaker>): Speaker? {
            val eligible = queue.filter { GroupRole.respondsToMention(it.role) }
            if (eligible.isEmpty()) return null
            mentioned.mapNotNull { id -> eligible.firstOrNull { it.companionId == id } }.firstOrNull()?.let { return it }
            eligible.firstOrNull { it.role == GroupRole.HOST }?.let { return it }
            return eligible.minByOrNull { lastSpokeAt[it.companionId] ?: -1 }
        }

        /** 这位在「最近一次别人开口之后」已经连说了几句。 */
        fun consecutiveCount(companionId: Long): Int = consecutive[companionId] ?: 0

        /**
         * 防互刷提示：本回合被同一对垄断时，给垄断者一句「换别人 / 换角度」；
         * 或者上一条正是它自己说的（连说），给 [SELF_CONTINUE_HINT]。返回空串表示不需要提示。
         *
         * 注意这里用的是结构信号（谁在说），不是文本相似度——模型会不停换词，
         * 「账本→利息→奶茶」每句字面都不同，只有交替模式是确定的。
         */
        fun conflictHint(companionId: Long): String {
            val pair = currentPairLoop()
            if (pair != null && companionId in pair.toList()) return PAIR_LOOP_HINT
            val last = history.lastOrNull { it.role == "assistant" } ?: return ""
            return if (last.senderId == companionId) SELF_CONTINUE_HINT else ""
        }

        /** 说了一句之后更新本回合状态。 */
        fun onSpoke(companionId: Long, text: String) {
            turnIndex += 1
            val saved = lastSpoken ?: return
            history += saved
            spokenIds += companionId
            lastSpokeAt[companionId] = history.lastIndex
            spokenThisRound[companionId] = (spokenThisRound[companionId] ?: 0) + 1
            // 「连说」只对真正连着说的那位累加，别人一开口就全部清零
            speakers.map { it.companionId }.forEach { id ->
                consecutive[id] = if (id == companionId) (consecutive[id] ?: 0) + 1 else 0
            }
            consecutivePair = if (previousText.isNotEmpty() && isRepeating(previousText, text, limits.jaccardLimit)) consecutivePair + 1 else 1
            previousText = text
            // 让别人也能被重新试一次：这一句改变了上下文
            tried.remove(companionId)
            requestNext = null
        }

        /**
         * 和上一条算不算复读。连续 [MAX_SIMILAR_STREAK] 条都在相似就判复读——
         * 单条相似可能只是正常的接话附和，连着相似才是真的卡住。
         * [consecutivePair] 在这里被真正使用（此前只累加不读，是死代码）。
         */
        fun similarToPrevious(text: String): Boolean =
            isRepeating(previousText, text, limits.jaccardLimit) && consecutivePair >= MAX_SIMILAR_STREAK

        /**
         * 对一位成员发一次请求（限时 25 秒），失败 / 超时 / 预算用光都返回 null。
         * [onDelta] 非空时才算「开播的流式请求」。
         */
        suspend fun ask(
            speaker: Speaker,
            companion: CompanionEntity,
            endpoint: com.rabbitc.aicompanion.core.ai.AiEndpointConfig,
            force: Boolean,
            hint: String,
            onDelta: ((String) -> Unit)? = null,
        ): String? {
            cooldowns[speaker.companionId]?.let { if (it > System.currentTimeMillis()) return null }
            if (!canCall()) return null
            val turn = GroupTurn(
                speaker = companion,
                endpoint = endpoint.forGroupChat(DEFAULT_OUTPUT_TOKENS),
                messages = buildGroupMessages(
                    speaker = speaker,
                    companions = companions,
                    members = members,
                    names = names,
                    profile = profile,
                    history = history,
                    turnIndex = turnIndex,
                    mentioned = mentioned,
                    force = force,
                    hint = hint,
                    userNickname = userNickname,
                    imageResolver = imageResolver,
                    toolCatalog = toolCatalog,
                    userLocation = userLocation,
                    weatherContext = weatherContext,
                ).degradeImagesForVision(endpoint.supportsVision),
                maxOutputTokens = DEFAULT_OUTPUT_TOKENS,
            )
            calls++
            val retryHint = AiFailurePolicy.regenerateNote("请求未完成")

            suspend fun request(activeTurn: GroupTurn): String? = try {
                withTimeoutOrNull(limits.requestTimeoutMs) {
                    generator.generate(activeTurn, onDelta = { delta -> onDelta?.invoke(delta) })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 可恢复失败先记下原因，交给外层决定重生成还是当沉默；
                // 不可恢复的确定性失败（Key / 余额 / 参数）不当成「故障」广播。
                if (e is AiException && AiFailurePolicy.retryable(e)) {
                    lastDeliveryFailure = speaker.companionId to AiFailurePolicy.reason(e)
                }
                if (e is AiException.RateLimit || e is AiException.Network) {
                    cooldowns[speaker.companionId] = System.currentTimeMillis() + limits.memberCooldownMs
                }
                null
            }

            val first = request(turn)
            if (first != null) {
                // 成功就清掉失败标记：否则它会残留到后面某次正常沉默，被误报成网络故障。
                if (lastDeliveryFailure?.first == speaker.companionId) lastDeliveryFailure = null
                // 占位符回显：模型把历史里的 `[图片]` / `[文件]` 当正文原样吐回来（实测传过 md 后会模仿）。
                // 这类回复群里没人看得懂，带增强提示词再要一次（只动尾部，不打穿稳定前缀）。
                if (GroupReply.isPlaceholderEcho(first, names.values) && canCall()) {
                    calls++
                    val echoNote = PromptTemplates.snippet("placeholder_retry_group").trim()
                    val second = request(turn.copy(messages = turn.messages + ChatMessage("user", echoNote)))
                    if (second != null && !GroupReply.isPlaceholderEcho(second, names.values)) return second
                    // 重发还是回显：当这一轮沉默，绝不落一条没人看得懂的占位气泡。
                    return null
                }
                return first
            }
            // 可恢复失败：带增强 hint 再打一次（只动提示词尾部，不打穿稳定区前缀）。
            // 重生成仍失败时 lastDeliveryFailure 还留在那，由 speak() emit 给用户看原因。
            if (lastDeliveryFailure?.first == speaker.companionId) {
                calls++
                val second = request(turn.copy(messages = turn.messages + ChatMessage("user", retryHint)))
                if (second != null) lastDeliveryFailure = null
                return second
            }
            return null
        }

        /** 落库 + 更新本轮状态（串行写）。 */
        suspend fun appendChat(
            speaker: Speaker,
            text: String,
            attachmentIds: List<Long> = emptyList(),
        ): MessageEntity {
            val saved = writeMessage(
                MessageEntity(
                    conversationId = session.conversationId,
                    role = "assistant",
                    content = text,
                    senderId = speaker.companionId,
                    senderName = speaker.name,
                    turnIndex = turnIndex + 1,
                    attachmentIds = attachmentIds.joinToString(",") { it.toString() },
                ),
            )
            lastSpoken = saved
            return saved
        }
    }

    private suspend fun writeMessage(message: MessageEntity): MessageEntity = writeMutex.withLock {
        val saved = store.append(message)
        store.touch(message.conversationId)
        saved
    }

    private suspend fun appendSystem(conversationId: Long, text: String) {
        writeMutex.withLock {
            store.append(MessageEntity(conversationId = conversationId, role = "system", content = text, senderName = "系统"))
        }
    }

    private fun forcedFallback(): String = "我先说：这事我不太同意，理由等下再说。"

    /** 插话标记。 */
    private class InterruptFlag {
        @Volatile var woken = false
            private set

        fun wake() {
            woken = true
        }
    }

    companion object {
        private const val NO_ONE = 0L

        /** 往回看几条历史判断「谁被点名了」。 */
        private const val CALLOUT_LOOKBACK = 4

        /**
         * 群聊单次发言的输出上限。原来是 200，只够一句纯文字；
         * 现在提示词允许在 image 数组里画 SVG，200 会把源码截在半截导致整条 JSON 解析失败。
         * 1024 够一句话 + 一张中等复杂 SVG，又不至于让每轮闲聊都跑满（max 是上限不是定额）。
         */
        private const val DEFAULT_OUTPUT_TOKENS = 1024

        /** 全员沉默兜底：只点名一次，要求「必须说话、别附和」。 */
        private const val FORCE_HINT = "这一轮你必须接一句，别附和，说出来你自己的看法。"

        /** 上一条就是自己说的：要求换个角度，别再顺着自己讲。 */
        private const val SELF_CONTINUE_HINT = "你刚说过一句了。不要顺着自己上一句继续讲，换个角度或者点别人一句。"

        /** 两人打乒乓球：点名让这位把话头交给还没说过的人，别再跟同一个人来回顶。 */
        private const val PAIR_LOOP_HINT =
            "这一轮你和有来有回顶太久了。别再接对方那句话，换一个还没开口的人来接，或者干脆换一个新话题、直接不说话也行。"

        /** 连续多少条和上一条相似才算复读（而不是正常的一句附和）。 */
        private const val MAX_SIMILAR_STREAK = 2

        /** 一次发言最多几轮工具回填（普通回复不占轮数）。 */
        private const val MAX_TOOL_ROUNDS = 3

        /** 工具直接回复在群聊里的长度上限，避免一张 SVG 把列表刷爆。 */
        private const val GROUP_DIRECT_REPLY_CHARS = 20_000
    }
}
