package com.rabbitc.aicompanion.core.group

import com.rabbitc.aicompanion.core.ai.AiEndpointConfig
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity

/**
 * 「对某个人说一句」的请求构造。
 *
 * 抽成独立函数，是为了让**并行预取**和**开播时的流式请求**用完全一样的输入——预取拿到的全文
 * 才能直接当作「这个人这一轮会说什么」，历史没变就不必再花第二次钱。
 */
internal fun buildGroupMessages(
    speaker: Speaker,
    companions: Map<Long, CompanionEntity>,
    members: List<GroupMemberEntity>,
    names: Map<Long, String>,
    profile: GroupPromptAssembler.GroupProfile,
    history: List<MessageEntity>,
    turnIndex: Int,
    mentioned: List<Long>,
    force: Boolean,
    hint: String,
    /** 把 `attachmentIds` 还原成 data-url 列表；给了才会真的把图发出去。 */
    imageResolver: (String) -> List<String> = { emptyList() },
    /** 用户昵称：群里叫用户的方式，只进可变区。 */
    userNickname: String = "",
    /** 插件工具短目录：进系统提示稳定区。 */
    toolCatalog: String = "",
    /** 用户位置 / 天气：只进可变区，由调用方读宿主缓存传入。 */
    userLocation: String = "",
    weatherContext: String = "",
): List<ChatMessage> {
    val companion = companions[speaker.companionId] ?: return emptyList()
    val trigger = when {
        speaker.companionId in mentioned ->
            GroupPromptAssembler.triggerText(speaker.name, mentioned = true, turnIndex = turnIndex)
        force -> "（这一轮大家都沉默了。你必须接一句，别附和，说出来你自己的看法。按上面的格式输出 JSON。）"
        else -> GroupPromptAssembler.triggerText(speaker.name, mentioned = false, turnIndex = turnIndex + 1)
    }
    return GroupPromptAssembler.buildMessages(
        speaker = companion,
        members = members,
        names = names,
        profile = profile,
        history = history,
        trigger = trigger,
        forceSpeak = force,
        conflictHint = hint,
        userNickname = userNickname,
        imageResolver = imageResolver,
        toolCatalog = toolCatalog,
        userLocation = userLocation,
        weatherContext = weatherContext,
    )
}

/**
 * 端点不支持视觉时把图换成文字占位。
 *
 * 群里三个人可能绑着不同的服务：把 data-url 塞给不支持视觉的端点会直接 400，
 * 整轮就废了。宁可让这位「看到一张图（暂时看不清）」，也不要让群聊停摆。
 */
internal fun List<ChatMessage>.degradeImagesForVision(supportsVision: Boolean): List<ChatMessage> =
    if (supportsVision) this else map { m ->
        if (m.images.isEmpty()) m else m.copy(images = emptyList(), content = m.content + " （这里有一张图，但你这次看不到，就按上下文接话）")
    }

/** 群聊请求用的端点：关掉思考模式，输出压短，流式。 */
internal fun AiEndpointConfig.forGroupChat(maxOutputTokens: Int): AiEndpointConfig =
    copy(streaming = true, maxOutputTokens = maxOutputTokens.coerceAtLeast(128), thinkingMode = 1)
