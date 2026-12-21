package com.rabbitc.aicompanion.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * 系统栏内边距处理。
 *
 * 应用从 Android 15（targetSdk 35）起强制全屏绘制，因此状态栏 / 导航栏区域由我们自己填充：
 * 标题栏把状态栏高度吸收进顶部内边距，让标题栏底色自然延伸进状态栏，页面顶部不出现色差条。
 */
object MetroInsets {

    /**
     * 根布局吸收系统栏（含手势条）高度：内容停在手势条上方，长页面也能滚到真正底部。
     * 插件详情这类根布局本身就是 ScrollView 时尤其需要，否则最后一张卡片会被手势条挡住、
     * 看起来像“拉不到底”。
     * @param root 页面根布局 View
     */
    fun padRoot(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        root.requestApplyInsets()
    }

    /**
     * 标题栏吸收状态栏高度，底色随 padding 一起延伸，让标题栏与状态栏连成一片无色差。
     *
     * 先记下原有四边 padding，监听器里只把 statusBars 高度叠加到 top，避免多次 inset 回调
     * 导致高度被反复累加。
     * @param head 二级页标题栏根 View
     */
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
     * @param view 需要避让键盘的输入区 View
     * @param baseBottom 无键盘时的底部内边距，默认取当前值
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

    /**
     * 把 root 底部 padding 区（手势横条所在那一条）涂成「紧邻其上方的底栏」颜色。
     *
     * 为什么不用 window.navigationBarColor：手势导航下系统导航栏是透明的，用户看到的那条
     * 其实是 root 自己的背景透出来的，改 window 颜色没用，必须在 View 层补这一层。
     *
     * 为什么自动探测而不写死 mcHead：四个根页面底部是 mcHead 导航栏，聊天 / 分享页底部是
     * 白色 qq_card 底栏，其余二级页面直接是 mcPageBg 页面底色。写死一个颜色会让另外两类
     * 页面在底栏和手势条之间出现一条色差线。这里取最靠下的可见子 View 的纯色背景，
     * 取不到就回退到 root 原背景色，绘制时实时探测，底栏可见性变化也能跟上。
     * @param root 页面根布局 View，其背景会被替换为 [BottomBarTintDrawable]
     */
    fun paintBottomBar(root: View) {
        if (root.background is BottomBarTintDrawable) return
        root.background = BottomBarTintDrawable(root, root.background)
    }
}

/** 只给宿主 View 的底部 padding 区着色，其余区域透传原背景。 */
private class BottomBarTintDrawable(
    private val host: View,
    private val base: Drawable?,
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        host.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> invalidateSelf() }
    }

    /**
     * 先绘制原背景，再在底部 padding 区覆盖一条探测出来的底栏同色矩形，
     * 使手势条区域与紧邻其上的底栏视觉连成一体。
     * @param canvas 宿主 View 的绘制画布
     */
    override fun draw(canvas: Canvas) {
        val b = bounds
        if (base != null) {
            base.bounds = b
            base.draw(canvas)
        }
        val height = host.paddingBottom
        if (height > 0) {
            paint.color = resolveBottomColor()
            canvas.drawRect(
                b.left.toFloat(), (b.bottom - height).toFloat(),
                b.right.toFloat(), b.bottom.toFloat(), paint,
            )
        }
    }

    /** 取最靠下的可见子 View 的纯色背景；没有底栏就用 root 原背景色。 */
    private fun resolveBottomColor(): Int {
        if (host is ViewGroup) {
            for (i in host.childCount - 1 downTo 0) {
                val child = host.getChildAt(i)
                if (child.visibility != View.VISIBLE) continue
                return solidColorOf(child.background) ?: solidColorOf(base) ?: Color.TRANSPARENT
            }
        }
        return solidColorOf(base) ?: Color.TRANSPARENT
    }

    /**
     * 从 Drawable 中取纯色值：只认纯色和单色 GradientDrawable，其余（图片 / 复杂 drawable）返回 null。
     * 这样底栏取色只会取到确定的纯色，不会把渐变/图片的某个像素误当底色。
     * @param d 待取色的 Drawable，可为 null
     * @return 纯色 ARGB 值，取不到返回 null
     */
    private fun solidColorOf(d: Drawable?): Int? = when (d) {
        is ColorDrawable -> d.color
        is GradientDrawable -> d.color?.defaultColor
        else -> null
    }

    /**
     * 同步透明度到底层与原背景，保持整体绘制一致。
     * @param alpha 0..255 的透明度
     */
    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        base?.alpha = alpha
        invalidateSelf()
    }

    /**
     * 同步颜色滤镜到底层与原背景，保持整体着色一致。
     * @param colorFilter 颜色滤镜，null 表示清除
     */
    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        base?.colorFilter = colorFilter
        invalidateSelf()
    }

    /**
     * 本 Drawable 底部着色、其余区域透传，含半透明像素，故返回 TRANSLUCENT，不做不透明优化。
     * @return [PixelFormat.TRANSLUCENT]
     */
    @Suppress("DeprecatedCallableAddReplaceWith")
    @Deprecated("No opacity optimization needed")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
