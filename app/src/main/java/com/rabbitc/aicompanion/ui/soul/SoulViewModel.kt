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

/** 灵魂画像页业务逻辑：分析、修改描述、停用、历史版本、证据查看。 */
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

    val soulEnabled = MutableStateFlow(true)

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
        viewModelScope.launch { soulEnabled.value = db.appSettingsDao().getBool("soul_enabled", true) }
    }

    fun selectCompanion(id: Long) {
        companionId.value = id
    }

    fun setSoulEnabled(enabled: Boolean) {
        soulEnabled.value = enabled
        viewModelScope.launch { db.appSettingsDao().setBool("soul_enabled", enabled) }
    }

    /** 手动触发画像分析。 */
    fun analyze() {
        val companionId0 = companionId.value
        if (companionId0 <= 0 || analyzing.value) return
        analyzing.value = true
        viewModelScope.launch {
            try {
                if (!db.appSettingsDao().getBool("soul_enabled", true)) {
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
                val existing = db.soulInsightDao().getByCompanion(companionId0)
                raw.forEach { r ->
                    val ev = r.evidence.filter { it in validIds }
                    val match = existing.firstOrNull { it.dimension == r.dimension }
                    if (match == null) {
                        db.soulInsightDao().upsert(
                            SoulInsightEntity(
                                companionId = companionId0,
                                dimension = r.dimension,
                                description = r.description,
                                evidenceMessageIds = "[" + ev.joinToString(",") + "]",
                                evidenceCount = ev.size,
                                confidence = r.confidence.coerceIn(0.0, 1.0),
                                version = 1,
                                enabled = true,
                            ),
                        )
                    } else if (match.description != r.description) {
                        db.insightHistoryDao().insert(
                            InsightHistoryEntity(
                                insightId = match.id,
                                version = match.version,
                                description = match.description,
                                confidence = match.confidence,
                            ),
                        )
                        db.soulInsightDao().upsert(
                            match.copy(
                                description = r.description,
                                evidenceMessageIds = "[" + ev.joinToString(",") + "]",
                                evidenceCount = ev.size,
                                confidence = r.confidence.coerceIn(0.0, 1.0),
                                version = match.version + 1,
                                enabled = true,
                                updatedAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                }
                lastResult.value = "画像已更新（${raw.size} 个维度）"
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
