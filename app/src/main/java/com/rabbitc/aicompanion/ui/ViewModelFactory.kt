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

    /**
     * 按请求的 [modelClass] 创建 ViewModel，把单例数据库注入 [creator] 完成实例化。
     *
     * 这里不按 [modelClass] 分派类型，而是把类型判断交给调用方传入的 [creator]，
     * 因此新增 ViewModel 时无需改动工厂本身；泛型擦除下的转型由 [creator] 保证，故抑制未检查转换。
     *
     * @param modelClass 请求创建的 ViewModel 类型（仅作 ViewModelProvider 契约，实际由 creator 决定）
     * @return 已注入数据库依赖的 ViewModel 实例
     */
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return creator(AppDatabase.get(context.applicationContext)) as T
    }
}
