package com.rabbitc.aicompanion.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.getInt
import com.rabbitc.aicompanion.core.data.db.setBool
import com.rabbitc.aicompanion.core.data.db.setInt
import com.rabbitc.aicompanion.ui.DbViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** 设置页业务逻辑：主动消息开关 / 空闲时长 / 免打扰时段 / 清除全部数据。 */
class SettingsViewModel(private val db: AppDatabase) : ViewModel() {

    val proactiveEnabled = MutableStateFlow(false)

    /** 安静多久后主动发消息（分钟，最短 15，步进 15）。 */
    val idleMinutes = MutableStateFlow(8 * 60)
    val quietStart = MutableStateFlow(22)
    val quietEnd = MutableStateFlow(8)

    init {
        viewModelScope.launch {
            proactiveEnabled.value = db.appSettingsDao().getBool("proactive_enabled", false)
            // 老版本存的是小时，读不到分钟值时按小时换算一次
            val minutes = db.appSettingsDao().getInt("proactive_idle_minutes", 0)
            idleMinutes.value = if (minutes > 0) {
                minutes
            } else {
                db.appSettingsDao().getInt("proactive_idle_hours", 8) * 60
            }
            quietStart.value = db.appSettingsDao().getInt("quiet_start_hour", 22)
            groupProactiveEnabled.value = db.appSettingsDao().getBool("group_proactive_enabled", false)
            groupIdleMinutes.value = db.appSettingsDao().getInt("group_proactive_idle_minutes", 120)
            quietEnd.value = db.appSettingsDao().getInt("quiet_end_hour", 8)
        }
    }

    fun setProactive(enabled: Boolean) {
        proactiveEnabled.value = enabled
        viewModelScope.launch { db.appSettingsDao().setBool("proactive_enabled", enabled) }
    }

    fun setIdleMinutes(minutes: Int) {
        idleMinutes.value = minutes
        viewModelScope.launch {
            db.appSettingsDao().setInt("proactive_idle_minutes", minutes)
            // 同步写一份小时数，兼容旧版读取逻辑
            db.appSettingsDao().setInt("proactive_idle_hours", (minutes / 60).coerceAtLeast(1))
        }
    }

    // ---------- 群聊离线推进 ----------

    /** 群聊离线推进开关（默认关闭：会在后台消耗额度）。 */
    val groupProactiveEnabled = MutableStateFlow(false)

    /** 群里安静多久之后允许后台继续聊（分钟）。 */
    val groupIdleMinutes = MutableStateFlow(120)

    fun setGroupProactive(enabled: Boolean) {
        groupProactiveEnabled.value = enabled
        viewModelScope.launch { db.appSettingsDao().setBool("group_proactive_enabled", enabled) }
    }

    fun setGroupIdleMinutes(minutes: Int) {
        groupIdleMinutes.value = minutes
        viewModelScope.launch { db.appSettingsDao().setInt("group_proactive_idle_minutes", minutes) }
    }
    fun setQuietStart(h: Int) {
        quietStart.value = h
        viewModelScope.launch { db.appSettingsDao().setInt("quiet_start_hour", h) }
    }

    fun setQuietEnd(h: Int) {
        quietEnd.value = h
        viewModelScope.launch { db.appSettingsDao().setInt("quiet_end_hour", h) }
    }

    /** 彻底清除全部本地数据，完成后回调。 */
    fun clearAll(onDone: () -> Unit) {
        viewModelScope.launch {
            db.clearAllTables()
            onDone()
        }
    }

    companion object {
        fun factory(context: Context) = DbViewModelFactory(context) { SettingsViewModel(it) }
    }
}
