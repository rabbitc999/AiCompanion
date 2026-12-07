package com.rabbitc.aicompanion.ui.soul

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.ai.AiServiceResolver
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.InsightHistoryEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.setBool
import com.rabbitc.aicompanion.core.soul.SoulAnalyzer
import com.rabbitc.aicompanion.core.soul.SoulStore
import com.rabbitc.aicompanion.core.soul.SoulUpdater
import com.rabbitc.aicompanion.ui.DbViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 记忆画像页业务逻辑：分析、修改描述、停用、历史版本、证据查看。 */
class SoulViewModel(private val db: AppDatabase) : ViewModel() {

    private val resolver = AiServiceResolver(db)

    val companions = db.companionDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val companionId = MutableStateFlow(0L)
    val selectedId: StateFlow<Long> = companionId

    @OptIn(ExperimentalCoroutinesApi::class)
    val insights: StateFlow<List<SoulInsightEntity>> = companionId
        .flatMapLatest { id ->
            if (id > 0) db.soulInsightDao().observeByCompanion(id) else flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val soulEnabled = MutableStateFlow(false)

    /** 记忆画像自动更新（默认关闭）。 */
    val autoUpdate = MutableStateFlow(false)

    data class HistoryState(val insight: SoulInsightEntity?, val history: List<InsightHistoryEntity> = emptyList())
    val history = MutableStateFlow(HistoryState(null))

    data class EvidenceState(val messages: List<MessageEntity> = emptyList())
    val evidence = MutableStateFlow(EvidenceState())

    val analyzing = MutableStateFlow(false)
    val lastResult = MutableStateFlow("")

    init {
        viewModelScope.launch {
            companions.collect { list ->
                if (list.isNotEmpty() && companionId.value == 0L) companionId.value = list.first().id
            }
        }
        viewModelScope.launch { soulEnabled.value = db.appSettingsDao().getBool("soul_enabled", false) }
        viewModelScope.launch { autoUpdate.value = db.appSettingsDao().getBool(SoulUpdater.KEY_AUTO, false) }
    }

    fun selectCompanion(id: Long) {
        companionId.value = id
    }

    fun setSoulEnabled(enabled: Boolean) {
        soulEnabled.value = enabled
        viewModelScope.launch { db.appSettingsDao().setBool("soul_enabled", enabled) }
    }

    /**
     * 记忆画像自动更新开关。
     *
     * 打开时把当前角色的「连续未更新轮数」清零，避免之前聊了很久、一开就立刻触发一次。
     */
    fun setAutoUpdate(enabled: Boolean) {
        autoUpdate.value = enabled
        viewModelScope.launch {
            db.appSettingsDao().setBool(SoulUpdater.KEY_AUTO, enabled)
            if (enabled && companionId.value > 0) SoulUpdater.resetTurns(db, companionId.value)
        }
    }

    /** 手动触发画像分析。 */
    fun analyze() {
        val companionId0 = companionId.value
        if (companionId0 <= 0 || analyzing.value) return
        analyzing.value = true
        viewModelScope.launch {
            try {
                if (!db.appSettingsDao().getBool("soul_enabled", false)) {
                    lastResult.value = "画像分析已关闭"
                    return@launch
                }
                val companion = db.companionDao().getById(companionId0) ?: return@launch
                val endpoint = resolver.resolve(companion)
                val conversationIds = db.conversationDao().getByCompanion(companionId0).map { it.id }
                val recent = if (conversationIds.isNotEmpty()) {
                    conversationIds.flatMap { db.messageDao().getByConversation(it) }.sortedBy { it.createdAt }.takeLast(80)
                } else {
                    emptyList()
                }
                val raw = withContext(Dispatchers.IO) { SoulAnalyzer.analyze(endpoint, recent) }
                if (raw.isEmpty()) {
                    lastResult.value = "对话内容还不足，多聊聊再分析吧"
                    return@launch
                }
                val validIds = recent.map { it.id }.toSet()
                val result = withContext(Dispatchers.IO) {
                    // 手动分析是用户主动点的：停用的维度可以重新启用
                    SoulStore.apply(db, companionId0, raw, validIds, respectDisabled = false)
                }
                lastResult.value =
                    if (result.changed == 0) "画像没有需要更新的地方" else "画像已更新（${result.changed} 个维度）"
            } catch (e: Exception) {
                lastResult.value = "分析失败：${e.message}"
            } finally {
                analyzing.value = false
            }
        }
    }

    fun editDescription(insight: SoulInsightEntity, description: String) {
        viewModelScope.launch {
            db.insightHistoryDao().insert(
                InsightHistoryEntity(
                    insightId = insight.id,
                    version = insight.version,
                    description = insight.description,
                    confidence = insight.confidence,
                ),
            )
            db.soulInsightDao().upsert(
                insight.copy(description = description, version = insight.version + 1, updatedAt = System.currentTimeMillis()),
            )
        }
    }

    /** 标记不准确：直接停用。 */
    fun markInaccurate(insight: SoulInsightEntity) {
        viewModelScope.launch { db.soulInsightDao().upsert(insight.copy(enabled = false)) }
    }

    fun setEnabled(insight: SoulInsightEntity, enabled: Boolean) {
        viewModelScope.launch { db.soulInsightDao().upsert(insight.copy(enabled = enabled)) }
    }

    fun delete(insight: SoulInsightEntity) {
        viewModelScope.launch {
            db.insightHistoryDao().deleteByInsight(insight.id)
            db.soulInsightDao().delete(insight.id)
        }
    }

    fun showHistory(insight: SoulInsightEntity) {
        viewModelScope.launch {
            history.value = HistoryState(insight, db.insightHistoryDao().getByInsight(insight.id))
        }
    }

    fun closeHistory() {
        history.value = HistoryState(null)
    }

    fun showEvidence(insight: SoulInsightEntity) {
        viewModelScope.launch {
            val ids = insight.evidenceMessageIds
                .removePrefix("[").removeSuffix("]")
                .split(",").mapNotNull { it.trim().toLongOrNull() }
            val msgs = ids.mapNotNull { db.messageDao().getById(it) }
            evidence.value = EvidenceState(msgs)
        }
    }

    fun closeEvidence() {
        evidence.value = EvidenceState()
    }

    companion object {
        fun factory(context: Context) = DbViewModelFactory(context) { SoulViewModel(it) }
    }
}
