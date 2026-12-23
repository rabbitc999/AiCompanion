package com.rabbitc.aicompanion.ui

import android.widget.EditText
import androidx.core.widget.doAfterTextChanged
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 编辑页自动保存：输入框停止改动 [delayMs] 毫秒后执行一次 [save]，
 * 期间任何新的输入都会重置计时；芯片 / 滑杆等非文本改动可调用 [trigger] 走同一条防抖路径。
 *
 * 页面退出时调用 [flush]：把还没等到防抖时机的最后一笔立刻落盘。
 * [flush] 用独立协程作用域启动，避免 Activity 结束后生命周期作用域被取消导致丢数据。
 * 回填已有数据时用 [enabled] 关掉监听，防止程序化 setText 误触发保存。
 */
class AutoSaveText(
    private val scope: CoroutineScope,
    private val enabled: () -> Boolean = { true },
    private val delayMs: Long = 600L,
    private val save: suspend () -> Unit,
) {
    /** 当前待执行的防抖任务；每次新改动都取消旧任务重新计时，确保只在「停手」后写一次。 */
    private var job: Job? = null

    /** 监听一组输入框；任一输入框变动都会重新计时。 */
    fun watch(vararg inputs: EditText) {
        inputs.forEach { input ->
            input.doAfterTextChanged {
                if (!enabled()) return@doAfterTextChanged
                schedule()
            }
        }
    }

    /** 非文本控件（芯片 / 滑杆 / 开关 / 头像）改动后触发一次自动保存。 */
    fun trigger() {
        if (!enabled()) return
        schedule()
    }

    /** 退出 Activity 前调用：有待落盘的改动就立刻补写，不等防抖。 */
    fun flush() {
        // 只有计时器还在等（job 活跃）才说明存在尚未落盘的改动；已触发过就别重复写。
        val pending = job?.isActive == true
        job?.cancel()
        if (!pending || !enabled()) return
        // onPause 之后 lifecycleScope 很快会被取消，补写必须用独立作用域；
        // SupervisorJob 让这一笔生命周期外的写入不受 Activity 生命周期影响。
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch { save() }
    }

    /** 取消旧计时并重排：连续输入期间不会中途落库，只在最后一次改动后等 [delayMs]。 */
    private fun schedule() {
        job?.cancel()
        job = scope.launch {
            delay(delayMs)
            // 计时到期再查一次 enabled：回填或并发写期间即使时间到也不落盘。
            if (enabled()) save()
        }
    }
}
