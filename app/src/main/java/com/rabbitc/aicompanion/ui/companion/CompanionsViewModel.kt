package com.rabbitc.aicompanion.ui.companion

import android.content.Context
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PersonalityDraft(
    val styles: List<String> = emptyList(),
    val dynamics: List<String> = emptyList(),
    val emotions: List<String> = emptyList(),
    val expressions: List<String> = emptyList(),
    val sliders: Map<String, Int> = emptyMap(),
    val customNote: String = "",
    /** 文字扮演资料：用户导入的长文本角色设定（世界观 / 人物小传等）。 */
    val longDoc: String = "",
)

class CompanionsViewModel(private val db: AppDatabase) : ViewModel() {

    private val json = Json

    val companions = db.companionDao().observeAll()

    /** 可作为角色绑定目标的服务（多模型路由）。 */
    val providers = db.aiProviderDao().observeAll()

    fun create(name: String, draft: PersonalityDraft, stage: String, providerId: Long, onDone: () -> Unit) {
        viewModelScope.launch {
            db.companionDao().upsert(
                CompanionEntity(
                    name = name.trim(),
                    personalityJson = json.encodeToString(PersonalityDraft.serializer(), draft),
                    relationshipStage = stage,
                    boundProviderId = providerId,
                ),
            )
            onDone()
        }
    }

    fun update(existing: CompanionEntity, name: String, draft: PersonalityDraft, stage: String, providerId: Long, onDone: () -> Unit) {
        viewModelScope.launch {
            db.companionDao().upsert(
                existing.copy(
                    name = name.trim(),
                    personalityJson = json.encodeToString(PersonalityDraft.serializer(), draft),
                    relationshipStage = stage,
                    boundProviderId = providerId,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            onDone()
        }
    }

    /**
     * 复制角色（保留人格设定的简化入口，不带记忆）。
     *
     * 完整复制走独立的 `CompanionDuplicateActivity`：那边可以改名字 / 关系 / 好感度，
     * 还能选是否带走记忆。这里只保留旧式「从头认识」的快捷复制，供非 UI 路径复用。
     */
    fun copy(existing: CompanionEntity, onDone: (CompanionEntity) -> Unit = {}) {
        viewModelScope.launch {
            var copyName = existing.name + " 副本"
            var n = 2
            while (db.companionDao().findByName(copyName).isNotEmpty()) {
                copyName = existing.name + " 副本$n"
                n++
            }
            val relation = com.rabbitc.aicompanion.core.relation.RelationCodec.read(existing.personalityJson)
            val fresh = com.rabbitc.aicompanion.core.companion.CompanionDuplicator.buildCopy(
                existing,
                com.rabbitc.aicompanion.core.companion.CompanionDuplicator.DuplicateOptions(
                    name = copyName,
                    kind = relation.kind,
                    affinity = com.rabbitc.aicompanion.core.relation.Affinity.DEFAULT,
                    copyMemory = false,
                ),
            )
            val id = db.companionDao().upsert(fresh)
            onDone(fresh.copy(id = id))
        }
    }

    // 「添加示例角色」和「删除角色」已经跟着界面搬走：
    // 前者在消息页空态（ConversationsViewModel.addSamples），后者在聊天设置页。
    // 这里只保留角色编辑页要用的选项表与冲突检测。

    companion object {
        // 内置标签统一从 SystemTraits 读：管理页要标出「系统标签不可管理」，
        // 不能在这里再抄一份常量，否则两处早晚会不一致。
        val STYLE_OPTIONS get() = com.rabbitc.aicompanion.core.companion.SystemTraits.STYLES
        val DYNAMICS_OPTIONS get() = com.rabbitc.aicompanion.core.companion.SystemTraits.DYNAMICS
        val EMOTION_OPTIONS get() = com.rabbitc.aicompanion.core.companion.SystemTraits.EMOTIONS
        val EXPRESSION_OPTIONS get() = com.rabbitc.aicompanion.core.companion.SystemTraits.EXPRESSIONS
        val SLIDERS get() = com.rabbitc.aicompanion.core.companion.SystemTraits.SLIDERS
        val STAGES = listOf("初识", "熟悉", "亲密", "稳定")

        /** 文字扮演材料存储上限（字符）：可存 10 万字，注入时仍按上下文预算截断。 */
        const val LONG_DOC_LIMIT = 100_000

        /** 互相矛盾的标签组合（说明为何矛盾）。 */
        private val CONFLICT_PAIRS = listOf(
            Triple("主动型", "被动型", "一个抢着推进、一个等着对方推进"),
            Triple("支配型", "服从型", "主导与顺从方向相反"),
            Triple("高冷", "黏人", "冷淡疏离与时刻粘人难以同时成立"),
            Triple("高冷", "撒娇", "冷淡疏离与主动撒娇难以同时成立"),
            Triple("直球", "腹黑", "有话直说与藏话迂回的表达逻辑相反"),
            Triple("毒舌", "温柔", "挖苦与体贴的基调相反"),
            Triple("理性", "戏剧化表达", "克制分析与夸张演绎基调相反"),
            Triple("现实主义", "浪漫", "现实考量与浪漫想象的基调相反"),
            Triple("情绪稳定", "敏感", "情绪不易波动与容易受伤难以同时成立"),
            Triple("短句", "长篇陪伴", "表达长度习惯相反"),
            Triple("正式克制", "贫嘴", "克制正式与插科打诨的语域相反"),
            Triple("慢热", "主动型", "慢热需要时间熟悉，主动型一开始就推进"),
        )

        /**
         * 检测所选性格标签 / 滑块中的矛盾组合。
         * 返回人类可读的矛盾说明列表；空列表表示无矛盾。
         */
        fun personalityConflicts(
            styles: List<String>,
            dynamics: List<String>,
            emotions: List<String>,
            expressions: List<String>,
            sliders: Map<String, Int> = emptyMap(),
            /** 用户在自定义标签管理页声明的矛盾规则 (a, b, 原因)。 */
            customRules: List<Triple<String, String, String>> = emptyList(),
        ): List<String> {
            val all = styles + dynamics + emotions + expressions
            val result = (CONFLICT_PAIRS + customRules)
                .filter { (a, b, _) -> a in all && b in all }
                .map { (a, b, why) -> "$a × $b：$why" }
                .toMutableList()
            if ((sliders["主动程度"] ?: 0) >= 70 && (sliders["黏人程度"] ?: 0) <= 20) {
                result += "主动程度很高但黏人程度很低：主动找你却又不粘人，行为动机可能不一致"
            }
            return result
        }

        fun factory(context: Context) = com.rabbitc.aicompanion.ui.DbViewModelFactory(context) {
            CompanionsViewModel(it)
        }
    }
}
