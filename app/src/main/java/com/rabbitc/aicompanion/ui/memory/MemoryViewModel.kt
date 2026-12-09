package com.rabbitc.aicompanion.ui.memory

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.memory.MemoryConfidence
import com.rabbitc.aicompanion.core.memory.MemoryExtractor
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.setBool
import com.rabbitc.aicompanion.ui.DbViewModelFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 长期记忆页业务逻辑：按角色隔离、确认 / 停用 / 编辑 / 删除。 */
class MemoryViewModel(private val db: AppDatabase) : ViewModel() {

    val companions = db.companionDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val companionId = MutableStateFlow(0L)
    val selectedId: StateFlow<Long> = companionId

    @OptIn(ExperimentalCoroutinesApi::class)
    val memories: StateFlow<List<MemoryEntity>> = companionId
        .flatMapLatest { id ->
            if (id > 0) db.memoryDao().observeByCompanion(id) else flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 灵魂画像：和长期记忆放在同一页展示，让用户一眼看到 AI 对自己的大致印象。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val insights: StateFlow<List<SoulInsightEntity>> = companionId
        .flatMapLatest { id ->
            if (id > 0) db.soulInsightDao().observeByCompanion(id) else flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val autoLearn = MutableStateFlow(true)

    init {
        viewModelScope.launch {
            companions.collect { list ->
                if (list.isNotEmpty() && companionId.value == 0L) companionId.value = list.first().id
            }
        }
        viewModelScope.launch { autoLearn.value = db.appSettingsDao().getBool("auto_memory_learn", true) }
        // 进页面再清一次：冷启动清理可能早于这次升级，这里保证低于阈值的历史待确认不会继续占列表
        viewModelScope.launch {
            db.memoryDao().deleteAllLowConfidencePending(MemoryExtractor.MIN_CAPTURE_CONFIDENCE)
        }
    }

    fun selectCompanion(id: Long) {
        companionId.value = id
    }

    fun setAutoLearn(enabled: Boolean) {
        autoLearn.value = enabled
        viewModelScope.launch { db.appSettingsDao().setBool("auto_memory_learn", enabled) }
    }

    fun confirm(memory: MemoryEntity) {
        viewModelScope.launch {
            db.memoryDao().setConfirmed(memory.id, confirmed = true, enabled = true)
            applySupersede(memory)
        }
    }

    fun setEnabled(memory: MemoryEntity, enabled: Boolean) {
        viewModelScope.launch {
            db.memoryDao().setConfirmed(memory.id, confirmed = true, enabled = enabled)
            if (enabled) applySupersede(memory)
        }
    }

    /** 批量启用 / 停用：和单条一样，点过就算确认过。 */
    fun setEnabled(ids: List<Long>, enabled: Boolean) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            db.memoryDao().setEnabledByIds(ids, enabled)
            if (enabled) {
                // 批量启用也要执行取代：先取出这些条目的 supersedesId
                db.memoryDao().getByCompanion(companionId.value)
                    .filter { it.id in ids && it.supersedesId > 0 }
                    .forEach { applySupersede(it) }
            }
        }
    }

    /**
     * 新记忆生效时，让它取代的旧条目失效——这样「叫妹妹」和「改叫糖果」不会同时进 prompt。
     */
    private suspend fun applySupersede(memory: MemoryEntity) {
        if (memory.supersedesId > 0 && memory.supersedesId != memory.id) {
            db.memoryDao().markSuperseded(memory.supersedesId, memory.id)
        }
    }

    fun delete(memory: MemoryEntity) {
        viewModelScope.launch { db.memoryDao().delete(memory.id) }
    }

    /** 批量删除：一次事务删掉勾选的记忆，避免逐条回调把列表刷花。 */
    fun delete(ids: List<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch { db.memoryDao().deleteByIds(ids) }
    }

    fun edit(memory: MemoryEntity, content: String, category: String) {
        viewModelScope.launch {
            db.memoryDao().upsert(memory.copy(content = content, category = category))
        }
    }

    companion object {
        val CATEGORIES = listOf("基本信息", "偏好", "事件", "关系", "其他")

        /** 三个分页：启用 / 待确认 / 已停用。 */
        const val TAB_ENABLED = 0
        const val TAB_PENDING = 1
        const val TAB_DISABLED = 2

        fun filterTab(all: List<MemoryEntity>, tab: Int): List<MemoryEntity> = when (tab) {
            TAB_ENABLED -> all.filter { it.confirmed && it.enabled }
            // 低可信度候选不进待确认（冷启动也会删，这里再挡一层，避免列表瞬间刷出来）
            TAB_PENDING -> all.filter { !it.confirmed && MemoryExtractor.isReliable(it.confidence) }
            else -> all.filter { it.confirmed && !it.enabled }
        }

        /** 可信度筛选：0 = 全部，1 = 高可信，2 = 低可信。 */
        const val CONFIDENCE_ALL = 0
        const val CONFIDENCE_HIGH = 1
        const val CONFIDENCE_LOW = 2

        /**
         * 分页 + 内容搜索 + 可信度筛选，一次算完。
         *
         * 抽成纯函数是为了能单测：UI 只负责把 query / confidence 传进来。
         */
        fun filter(
            all: List<MemoryEntity>,
            tab: Int,
            query: String = "",
            confidence: Int = CONFIDENCE_ALL,
        ): List<MemoryEntity> {
            val keyword = query.trim()
            return filterTab(all, tab)
                .filter { keyword.isBlank() || it.content.contains(keyword, ignoreCase = true) }
                .filter {
                    when (confidence) {
                        CONFIDENCE_HIGH -> it.confidence >= MemoryConfidence.THRESHOLD
                        CONFIDENCE_LOW -> it.confidence < MemoryConfidence.THRESHOLD
                        else -> true
                    }
                }
        }

        fun factory(context: Context) = DbViewModelFactory(context) { MemoryViewModel(it) }
    }
}
