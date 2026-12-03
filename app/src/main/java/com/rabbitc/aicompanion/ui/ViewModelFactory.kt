package com.rabbitc.aicompanion.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.rabbitc.aicompanion.core.data.db.AppDatabase

/**
 * 统一 ViewModel 工厂：把唯一的入口依赖 [AppDatabase] 注入各 ViewModel。
 *
 * 各 ViewModel 只暴露 `companion object { fun factory(context) }`，
 * Fragment 侧用 `by viewModels { XxxViewModel.factory(requireContext()) }` 取实例，
 * 业务逻辑与 UI（XML / ViewBinding）彻底解耦。
 */
class DbViewModelFactory(
    private val context: Context,
    private val creator: (AppDatabase) -> ViewModel,
) : ViewModelProvider.Factory {

    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return creator(AppDatabase.get(context.applicationContext)) as T
    }
}
