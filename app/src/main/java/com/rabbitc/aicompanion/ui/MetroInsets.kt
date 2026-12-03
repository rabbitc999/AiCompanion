package com.rabbitc.aicompanion.ui

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * 系统栏内边距处理。
 *
 * 应用从 Android 15（targetSdk 35）起强制全屏绘制，因此状态栏 / 导航栏区域由我们自己填充：
 * 标题栏把状态栏高度吸收进顶部内边距，让标题栏底色自然延伸进状态栏，页面顶部不出现色差条。
 */
object MetroInsets {

    /** 标题栏吸收状态栏高度（底色随 padding 一起延伸）。 */
    fun padHead(head: View) {
        val left = head.paddingLeft
        val top = head.paddingTop
        val right = head.paddingRight
        val bottom = head.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(head) { v, insets ->
            val inset = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            v.setPadding(left, top + inset, right, bottom)
            insets
        }
        head.requestApplyInsets()
    }

    /**
     * 输入区避让输入法：把「输入法高度 - 导航栏高度」作为底部内边距，
     * 键盘弹起时输入框正好贴在键盘上方（底栏此时由 Activity 隐藏）。
     */
    fun padForIme(view: View, baseBottom: Int = view.paddingBottom) {
        val left = view.paddingLeft
        val top = view.paddingTop
        val right = view.paddingRight
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.setPadding(left, top, right, baseBottom + (ime - bars).coerceAtLeast(0))
            insets
        }
        view.requestApplyInsets()
    }
}
