package com.rabbitc.aicompanion.ui

import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.setBool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「读心术」提示的隐藏状态：用于点「聊天记忆」入口前的确认框。
 *
 * 提示本身不是警告，只是在用户翻看 Ta 的内心活动时补一句分寸感；
 * 偏好落在 [AppDatabase.appSettingsDao] 里，与现有的 `memory_edit_warning_hidden_single`
 * 同一套机制，不动文件、不新增表。
 */
object MindReadingHint {

    /** 「聊天记忆」入口确认框的隐藏键；点「不再提示」后写入，之后直接进页。 */
    const val KEY_MEMORY = "mind_reading_hint_hidden_memory"

    /** 是否已被用户点「不再提示」隐藏。 */
    suspend fun isHidden(db: AppDatabase, key: String): Boolean = withContext(Dispatchers.IO) {
        db.appSettingsDao().getBool(key, false)
    }

    /** 记住用户不再想看到这条提示。 */
    suspend fun hide(db: AppDatabase, key: String) {
        withContext(Dispatchers.IO) {
            db.appSettingsDao().setBool(key, true)
        }
    }
}
