package com.rabbitc.aicompanion.core.group

import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.plugin.PluginManager
import com.rabbitc.aicompanion.core.reply.ToolIntent
import com.rabbitc.aicompanion.core.tool.ChatToolGate
import com.rabbitc.aicompanion.core.tool.ToolCall
import com.rabbitc.aicompanion.core.tool.ToolDirectReply
import java.util.UUID

/**
 * 群聊的插件工具桥接。
 *
 * 单聊的编排在 ChatViewModel；群聊是「一问多答」，不能复用那套状态机。
 * 这里只做一件事：把群成员 JSON 里的 tool_calls 执行掉，结果写回**内存 history**
 * （不落库、不上屏），让同一位成员下一轮能看到；工具自带 direct_reply 时直接返回正文。
 */
interface GroupToolBridge {
    /** 稳定区用的短目录；空串表示不开启群聊工具。 */
    fun catalogText(): String

    suspend fun run(
        conversationId: Long,
        intents: List<ToolIntent>,
        history: MutableList<MessageEntity>,
        onBubble: suspend (String, Boolean) -> Unit,
    ): GroupToolOutcome
}

data class GroupToolOutcome(
    /** 非空表示工具直接回复用户；编排层直接落这条成员消息，不再请求 AI。 */
    val directText: String? = null,
    /** 没有直接回复时需要再问一次 AI，让它根据回填结果说话。 */
    val shouldContinue: Boolean = true,
)

/** 进程级 PluginManager 的真实实现。JVM 单测不传这个实现，群聊行为保持原样。 */
class AndroidGroupToolBridge(
    private val manager: PluginManager,
) : GroupToolBridge {
    override fun catalogText(): String {
        if (!ChatToolGate.ENABLED) return ""
        return manager.registry?.catalogText().orEmpty()
    }

    override suspend fun run(
        conversationId: Long,
        intents: List<ToolIntent>,
        history: MutableList<MessageEntity>,
        onBubble: suspend (String, Boolean) -> Unit,
    ): GroupToolOutcome {
        val registry = manager.registry
        if (registry == null || intents.isEmpty()) return GroupToolOutcome()

        val direct = mutableListOf<ToolDirectReply>()
        intents.take(MAX_TOOL_CALLS).forEach { intent ->
            when {
                intent.isLoadSkill -> {
                    val skill = manager.skillFor(intent.name)
                    if (skill.isBlank()) {
                        history += note(
                            conversationId,
                            "插件工具调用失败，因此无法获取${registry.briefOf(intent.name)}；该工具没有可加载的说明。",
                        )
                    } else {
                        history += note(
                            conversationId,
                            "已加载插件工具「${intent.name}」的完整用法（客户端注入，不是用户新消息）。" +
                                "请按下面的调用协议给出 tool_calls，不要再请求加载。\n\n" +
                                skill.take(MAX_SKILL_CHARS),
                        )
                    }
                }

                intent.isInvoke -> {
                    val label = manager.displayNameForTool(intent.name)
                    val error = registry.validateArgs(intent.name, intent.arguments)
                    if (error != null) {
                        onBubble(label, false)
                        val skill = manager.skillFor(intent.name)
                        history += note(
                            conversationId,
                            "上次工具参数不合法：$error。下面是该工具的完整用法，请重新给出 tool_call。" +
                                if (skill.isBlank()) "" else "\n\n" + skill.take(MAX_SKILL_CHARS),
                        )
                    } else {
                        val result = registry.dispatch(
                            ToolCall(UUID.randomUUID().toString(), intent.name, intent.arguments),
                        )
                        onBubble(label, result.ok)
                        if (result.directReply?.hasContent == true) {
                            direct += result.directReply!!
                        } else if (result.ok) {
                            history += note(
                                conversationId,
                                "工具 ${intent.name} 调用成功，结果如下（客户端注入，不是用户新消息）：\n" +
                                    result.content.take(MAX_RESULT_CHARS),
                            )
                        } else if (result.systemError) {
                            history += note(
                                conversationId,
                                "工具 ${intent.name} 运行出错或超时（客户端注入，不是用户新消息）。" +
                                    "这是工具故障，请如实告诉用户“工具出错了，因此无法获取" +
                                    "${registry.briefOf(intent.name).ifBlank { intent.name }}”，" +
                                    "不要解释技术原因，不要复述错误文本，也不要编造结果。",
                            )
                        } else {
                            history += note(
                                conversationId,
                                "工具 ${intent.name} 返回了说明性失败，不是崩溃（客户端注入，不是用户新消息）。" +
                                    "结果如下，请把其中的 error 说明如实转述给用户，不要说工具出错了，" +
                                    "也不要编造结果：\n" + result.content.take(MAX_RESULT_CHARS),
                            )
                        }
                    }
                }

                else -> history += note(
                    conversationId,
                    "插件工具调用失败，因此无法获取${registry.briefOf(intent.name)}；工具意图无法识别。",
                )
            }
        }
        if (direct.isNotEmpty()) {
            return GroupToolOutcome(directText = direct.joinToString("\n\n") { it.asMessageText() })
        }
        return GroupToolOutcome()
    }

    /** 工具回填只进内存 history，故意用负数 id，绝不写库、绝不出现在聊天列表。 */
    private fun note(conversationId: Long, text: String): MessageEntity = MessageEntity(
        id = -System.nanoTime(),
        conversationId = conversationId,
        role = "user",
        senderId = -1L,
        senderName = "工具结果",
        content = DshContext.CONTEXT_HEADER + "\n" + text + "\n" + DshContext.CONTEXT_FOOTER,
    )

    companion object {
        private const val MAX_TOOL_CALLS = 8
        private const val MAX_SKILL_CHARS = 12_000
        private const val MAX_RESULT_CHARS = 16_000
    }
}
