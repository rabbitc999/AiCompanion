package com.rabbitc.aicompanion.ui.memory

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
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

    /** 记忆画像：和长期记忆放在同一页展示，让用户一眼看到 AI 对自己的大致印象。 */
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
            db.memoryDao().deleteAllLowConfidencePending(MemoryExtractor.MIN_CONFIDENCE)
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
        viewModelScope.launch { db.memoryDao().setConfirmed(memory.id, confirmed = true, enabled = true) }
    }

    fun setEnabled(memory: MemoryEntity, enabled: Boolean) {
        viewModelScope.launch { db.memoryDao().setConfirmed(memory.id, confirmed = true, enabled = enabled) }
    }

    fun delete(memory: MemoryEntity) {
        viewModelScope.launch { db.memoryDao().delete(memory.id) }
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

        fun filter(all: List<MemoryEntity>, tab: Int): List<MemoryEntity> = when (tab) {
            TAB_ENABLED -> all.filter { it.confirmed && it.enabled }
            // 低可信度候选不进待确认（冷启动也会删，这里再挡一层，避免列表瞬间刷出来）
            TAB_PENDING -> all.filter { !it.confirmed && MemoryExtractor.isReliable(it.confidence) }
            else -> all.filter { it.confirmed && !it.enabled }
        }

        fun factory(context: Context) = DbViewModelFactory(context) { MemoryViewModel(it) }
    }
}
