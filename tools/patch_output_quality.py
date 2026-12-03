import io

# ---------------- 1) 客户端：温度上限 + 频率/存在惩罚 + 重试不叠加 ----------------
p = 'app/src/main/java/com/rabbitc/aicompanion/core/ai/OpenAiCompatibleClient.kt'
s = open(p, encoding='utf-8').read()

s = s.replace(
    '''        put("temperature", config.temperature)
        put("max_tokens", config.maxOutputTokens)''',
    '''        // 温度上限写死在客户端：实测超过 1.2 后模型容易整段「词语乱序」退化，
        // 而且一旦历史里出现一条这种内容，后面的回复会不断模仿它。
        put("temperature", config.temperature.coerceIn(0.0, MAX_TEMPERATURE))
        put("max_tokens", config.maxOutputTokens)
        // 轻微惩罚，抑制「同一动作/同一句话反复说」的复读机现象
        put("frequency_penalty", FREQUENCY_PENALTY)
        put("presence_penalty", PRESENCE_PENALTY)''',
    1,
)

# 重试前清空缓冲；已经吐出过内容就不再重试（否则两次生成会拼在一起）
s = s.replace(
    '''        while (true) {
            val request = Request.Builder()''',
    '''        while (true) {
            sb.setLength(0)
            val request = Request.Builder()''',
    1,
)
s = s.replace(
    '''                if (call.isCanceled()) throw AiException.Cancelled
                if (attempt < maxRetries && currentCoroutineContext().isActive) {''',
    '''                if (call.isCanceled()) throw AiException.Cancelled
                // 已经向前端吐过增量就不要再重试：第二次生成会接在第一次后面，
                // 用户看到的会是两段话缝在一起的「乱码」。
                if (attempt < maxRetries && sb.isEmpty() && currentCoroutineContext().isActive) {''',
    1,
)

s = s.replace(
    '''    companion object {
        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()''',
    '''    companion object {
        /** 超过这个温度，模型很容易开始「语义乱序」式的退化输出。 */
        const val MAX_TEMPERATURE = 1.2
        private const val FREQUENCY_PENALTY = 0.3
        private const val PRESENCE_PENALTY = 0.2

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()''',
    1,
)

open(p, 'w', encoding='utf-8').write(s)

# ---------------- 2) Prompt：输出规范 + 长文档上限 ----------------
p = 'app/src/main/java/com/rabbitc/aicompanion/core/prompt/PromptAssembler.kt'
s = open(p, encoding='utf-8').read()

s = s.replace(
    '''        if (p.longDoc.isNotBlank()) {
            sb.append("\\n角色设定资料（文字扮演长文本，请始终遵循其中的设定与说话风格）：\\n")
            sb.append(p.longDoc)
            sb.append("\\n")
        }''',
    '''        if (p.longDoc.isNotBlank()) {
            sb.append("\\n角色设定资料（文字扮演长文本，仅作为设定与语气参考，不要照搬其中的句子）：\\n")
            sb.append(
                if (p.longDoc.length > LONG_DOC_CONTEXT_LIMIT) {
                    p.longDoc.take(LONG_DOC_CONTEXT_LIMIT) + "\\n…（后文省略）"
                } else {
                    p.longDoc
                },
            )
            sb.append("\\n")
        }''',
    1,
)

s = s.replace(
    '''        sb.append("边界：所有互动均为虚构角色表达；不得生成威胁、跟踪、现实控制、孤立用户或情感勒索内容；")''',
    '''        sb.append("表达规范：\\n")
        sb.append("- 每次回复 1～4 句，像发微信一样自然，不要长篇独白；\\n")
        sb.append("- 括号里的动作最多一处、不超过 20 字，不要堆砌动作描写；\\n")
        sb.append("- 不要重复同一句话、同一动作或同一句式；不要生造词、不要把字词随意拼凑；\\n")
        sb.append("- 如果上下文里出现语义混乱的内容，不要模仿它的写法，用通顺的现代汉语回复。\\n")
        sb.append("边界：所有互动均为虚构角色表达；不得生成威胁、跟踪、现实控制、孤立用户或情感勒索内容；")''',
    1,
)

s = s.replace(
    '''    private val json = Json { ignoreUnknownKeys = true }''',
    '''    private val json = Json { ignoreUnknownKeys = true }

    /** 文字扮演资料注入上下文的上限（字符）：整篇塞进去既贵又容易带偏文风。 */
    const val LONG_DOC_CONTEXT_LIMIT = 6000''',
    1,
)

open(p, 'w', encoding='utf-8').write(s)

# ---------------- 3) 温度滑块上限 1.2 + 提示文案 ----------------
p = 'app/src/main/res/layout/activity_provider_edit.xml'
s = open(p, encoding='utf-8').read()
s = s.replace(
    '''                android:stepSize="0.05"
                android:valueFrom="0"
                android:valueTo="2" />''',
    '''                android:stepSize="0.05"
                android:valueFrom="0"
                android:valueTo="1.2" />''',
    1,
)
s = s.replace(
    'android:text="温度偏高（建议 0.7–1.0）：超过 1.2 模型容易开始胡言乱语、句子重复错乱"',
    'android:text="温度偏高（建议 0.7–1.0）：再拉高模型容易开始胡言乱语、词语乱序"',
    1,
)
open(p, 'w', encoding='utf-8').write(s)

p = 'app/src/main/java/com/rabbitc/aicompanion/ui/provider/ProviderEditActivity.kt'
s = open(p, encoding='utf-8').read()
s = s.replace('binding.tempWarning.isVisible = value > 1.2f', 'binding.tempWarning.isVisible = value > 1.0f', 1)
s = s.replace('binding.tempWarning.isVisible = temp > 1.2f', 'binding.tempWarning.isVisible = temp > 1.0f', 1)
s = s.replace(
    'val temp = (item?.temperature ?: 0.8).toFloat().coerceIn(0f, 2f)',
    'val temp = (item?.temperature ?: 0.8).toFloat().coerceIn(0f, 1.2f)',
    1,
)
open(p, 'w', encoding='utf-8').write(s)

# ---------------- 4) 删除单条消息 ----------------
p = 'app/src/main/java/com/rabbitc/aicompanion/ui/chat/ChatViewModel.kt'
s = open(p, encoding='utf-8').read()
s = s.replace(
    '''    fun toggleFavorite(message: MessageEntity) {''',
    '''    /** 删掉单条消息：用于清理已经「糊掉」的回复，避免它继续带偏后面的文风。 */
    fun deleteMessage(message: MessageEntity) {
        if (message.id <= 0) return
        viewModelScope.launch { db.messageDao().deleteById(message.id) }
    }

    fun toggleFavorite(message: MessageEntity) {''',
    1,
)
open(p, 'w', encoding='utf-8').write(s)

p = 'app/src/main/java/com/rabbitc/aicompanion/ui/chat/ChatActivity.kt'
s = open(p, encoding='utf-8').read()
s = s.replace(
    '''        if (msg.role == "user") {
            labels += "标记记忆"
            actions += { vm.markAsMemory(msg) }
        }''',
    '''        if (msg.role == "user") {
            labels += "标记记忆"
            actions += { vm.markAsMemory(msg) }
        }

        labels += "删除这条消息"
        actions += { vm.deleteMessage(msg) }''',
    1,
)
open(p, 'w', encoding='utf-8').write(s)

print('ai quality fixes applied')
