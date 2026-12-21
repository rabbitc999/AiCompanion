package com.rabbitc.aicompanion.core.theme

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.annotation.StyleRes
import androidx.core.content.ContextCompat
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.chat.MainActivity

/**
 * 配色方案（AGENTS.md §7.11）。
 *
 * 界面结构只有一套，气质靠颜色换：同一页在「天青」下像聊天软件，在「樱粉」下像恋人，
 * 在「薄荷」下更像一个能安静待着的角落。所以在收尾阶段补上这一层，而不是给每类人做一套 UI。
 *
 * 实现方式是**主题覆盖**：布局里全部引用 `?attr/mcAccent` 这类语义属性（见 values/attrs.xml），
 * 每套配色的差异只写在 values/theme_palettes.xml 的一个 ThemeOverlay 里。
 * 切配色 = 换一个 overlay 再重建界面，不需要任何布局代码分支，也不会出现「改了一半还是蓝的」。
 *
 * 注意：枚举里直接存 `@StyleRes` / `@ColorRes` 的 id，颜色本身不写死在 Kotlin 里——
 * 调色板只有 XML 一处真源。
 */
object ThemeStyle {

    private const val PREFS = "ui_theme"
    private const val KEY_PALETTE = "palette"

    /**
     * 五套人群配色。`label` / `tagline` 就是选择页上的名字与一句话说明，
     * 不写「蓝色 / 粉色」而写气质，因为用户是照着「我想让它像谁」选的。
     */
    enum class Palette(
        val id: String,
        val label: String,
        val tagline: String,
        @StyleRes val overlay: Int,
        /** 选择页上的三个色点：主色 / 浅主色 / 浮层色。 */
        @ColorRes val swatchAccent: Int,
        @ColorRes val swatchSoft: Int,
        @ColorRes val swatchBubble: Int,
    ) {
        SKY(
            id = "sky",
            label = "天青",
            tagline = "清爽、克制，像聊天软件本来的样子",
            overlay = R.style.ThemeOverlay_Companion_Sky,
            swatchAccent = R.color.pal_sky_accent,
            swatchSoft = R.color.pal_sky_accent_soft,
            swatchBubble = R.color.pal_sky_bubble,
        ),
        SAKURA(
            id = "sakura",
            label = "樱粉",
            tagline = "温柔偏软，适合恋爱与陪伴",
            overlay = R.style.ThemeOverlay_Companion_Sakura,
            swatchAccent = R.color.pal_sakura_accent,
            swatchSoft = R.color.pal_sakura_accent_soft,
            swatchBubble = R.color.pal_sakura_bubble,
        ),
        MINT(
            id = "mint",
            label = "薄荷",
            tagline = "治愈安静，情绪低落时看着不吵",
            overlay = R.style.ThemeOverlay_Companion_Mint,
            swatchAccent = R.color.pal_mint_accent,
            swatchSoft = R.color.pal_mint_accent_soft,
            swatchBubble = R.color.pal_mint_bubble,
        ),
        TARO(
            id = "taro",
            label = "香芋",
            tagline = "梦幻二次元，适合爱玩设定的你",
            overlay = R.style.ThemeOverlay_Companion_Taro,
            swatchAccent = R.color.pal_taro_accent,
            swatchSoft = R.color.pal_taro_accent_soft,
            swatchBubble = R.color.pal_taro_bubble,
        ),
        AMBER(
            id = "amber",
            label = "暖阳",
            tagline = "温暖熟成，像日常里一直亮着的一盏灯",
            overlay = R.style.ThemeOverlay_Companion_Amber,
            swatchAccent = R.color.pal_amber_accent,
            swatchSoft = R.color.pal_amber_accent_soft,
            swatchBubble = R.color.pal_amber_bubble,
        ),
    }

    /** 选择页按这个顺序排：默认、柔和、治愈、幻想、成熟。 */
    fun all(): List<Palette> = Palette.entries.toList()

    /** 旧版本存的脏值（或卸载重装前的值）一律回落默认，不让设置页空着。 */
    fun of(id: String?): Palette =
        Palette.entries.firstOrNull { it.id == id } ?: Palette.SKY

    /**
     * 获取当前值。
     * @param context 上下文
     */
    fun current(context: Context): Palette =
        of(prefs(context).getString(KEY_PALETTE, null))

    /**
     * 保存。
     * @param context 上下文
     * @param palette 输入参数 palette
     */
    fun save(context: Context, palette: Palette) {
        prefs(context).edit().putString(KEY_PALETTE, palette.id).apply()
    }

    /**
     * 把当前配色套到 Activity 上，**必须在 `super.onCreate()` 之前调用**：
     * 布局一旦标记 inflate，`?attr/` 就已经解析完，事后再套 overlay 界面不会变。
     *
     * 状态栏颜色顺带显式写一次：window 的背景色在 attach 时就定了，
     * 只靠 overlay 里的 `android:statusBarColor` 在部分机型上不生效。
     */
    fun applyTo(activity: Activity) {
        activity.theme.applyStyle(current(activity).overlay, true)
        val headColor = color(activity, R.attr.mcHead)
        runCatching {
            activity.window?.statusBarColor = headColor
            // 三键导航的机型由系统画导航栏，这里也要跟着配色走；手势导航下再靠
            // 下面的 View 层兜底（那条是 root 背景透出来的，改 window 颜色没用）。
            activity.window?.navigationBarColor = headColor
        }
        // 必须在第一帧绘制前刷上手势条底色，不能用 decorView.post()：post 排在消息队列尾，
        // 常晚于新 Activity 首帧，页面会先露出白色 root 背景再跳成主题色（切 tab 时尤其明显）。
        // OnPreDrawListener 在 measure/layout 之后、draw 之前触发，且此时 root 已 inflate，
        // 一帧不落地完成着色；执行后立刻摘掉监听，不影响后续绘制。
        val decor = activity.window?.decorView ?: return
        decor.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            /**
             * 绘制前回调。
             * @return 是否成立
             */
            override fun onPreDraw(): Boolean {
                decor.viewTreeObserver.removeOnPreDrawListener(this)
                val content = activity.findViewById<View>(android.R.id.content) as? ViewGroup
                val root = content?.getChildAt(0)
                if (root != null) MetroInsets.paintBottomBar(root)
                return true
            }
        })
    }

    /** 解析当前主题里的语义色，给代码里需要动态取色的地方用（图表、动态着色等）。 */
    @ColorInt
    fun color(context: Context, @AttrRes attr: Int): Int {
        val value = TypedValue()
        if (!context.theme.resolveAttribute(attr, value, true)) return 0
        return if (value.resourceId != 0) {
            ContextCompat.getColor(context, value.resourceId)
        } else {
            value.data
        }
    }

    /**
     * 切换配色后重建界面：清掉整条栈、重新进首页。
     *
     * 为什么不直接 `recreate()`：首页 / 聊天页 / 设置页是不同 Activity，它们不会跟着重建，
     * 结果就是「刚换的那一页变粉了、退回首页还是蓝的」。清栈重进虽然重一点，但一定一致。
     * 配色入口在设置页，清栈回首页后再让用户自己回设置；至少不会出现半新半旧的界面。
     */
    fun restartHome(context: Context) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        context.startActivity(intent)
    }

    /**
     * 读取偏好设置。
     * @param context 上下文
     */
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
