package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import androidx.annotation.StyleRes
import com.rabbitc.aicompanion.R
import java.io.File
import java.io.FileOutputStream

/**
 * 聊天背景（AGENTS.md §7.10）：5 档预设 + 1 张自定义图。
 *
 * 单聊和群聊**共用同一份**背景设置：全局一个键，换一次所有会话都生效。
 * 老版本曾把单聊/群聊分开存（`group_chat_bg`），读取时回落兼容，老用户升级后
 * 不会突然丢掉群聊背景；一旦重新设置就统一写进新键。
 *
 * 入口在系统设置主页「聊天背景」（见 SettingsActivity）、会话内的聊天设置页，
 * 以及配色样式页（ThemeStyleActivity，可直接在这页选）。
 */
object ChatBackgrounds {

    /** 自定义图在选项列表里的下标，紧跟在 5 个预设之后。 */
    const val CUSTOM_INDEX = 5

    /** 预设背景，下标就是存进 `app_settings` 的值。 */
    private val PRESETS = intArrayOf(
        R.color.qq_page_bg,
        R.drawable.bg_chat_1,
        R.drawable.bg_chat_2,
        R.drawable.bg_chat_3,
        R.drawable.bg_chat_4,
    )

    /** 选项名，顺序和 [PRESETS] 一一对应，最后一个留给相册。 */
    private val LABELS = arrayOf(
        "浅灰背景",
        "蓝色渐变",
        "粉色渐变",
        "绿色渐变",
        "紫色渐变",
        "从相册选一张…",
    )

    /** 预设档数；测试用它保证 [LABELS] 没漏项。 */
    fun presetCount(): Int = PRESETS.size

    fun labelOf(index: Int): String = LABELS.getOrElse(index) { LABELS[0] }

    fun labels(): Array<String> = LABELS.copyOf()

    /** 越界的下标一律回落默认，避免旧版本存的脏值把页面刷成透明。 */
    fun resourceAt(index: Int): Int = PRESETS.getOrElse(index) { PRESETS[0] }

    /**
     * 启动页装饰配色：跟聊天背景走，不跟主题配色走。
     *
     * 用户在「配色样式」页能分别选主题配色和聊天背景，这两件事互不影响：
     * 选了樱粉主题但聊天背景还是浅灰 / 自定义图时，启动页按约定回落蓝色渐变，
     * 所以「粉色主题 + 蓝色启动页」不是串色。只有聊天背景选了粉 / 绿 / 紫渐变，
     * 启动页才换成对应色。映射在这里集中，SplashActivity 只管套 overlay。
     */
    @StyleRes
    fun splashOverlay(index: Int): Int = when (index) {
        2 -> R.style.ThemeOverlay_Companion_Sakura
        3 -> R.style.ThemeOverlay_Companion_Mint
        4 -> R.style.ThemeOverlay_Companion_Taro
        // 浅灰(0)、蓝色渐变(1)、自定义(5) 和异常值都回落蓝色渐变。
        else -> R.style.ThemeOverlay_Companion_Sky
    }

    /** 全局唯一的背景键；`backgroundKey` 在 SQLite 里就是主键。 */
    const val KEY = "chat_bg"

    /** 老版本的群聊背景键，仅用于读取回落兼容，不再写入。 */
    private const val LEGACY_GROUP_KEY = "group_chat_bg"

    /**
     * 读取背景下标：优先新键，没有再回落老群聊键，最后默认 0。
     *
     * 读取方传一个按键取值的 lambda（通常是 DAO 的挂起查询），这样 [ChatBackgrounds]
     * 依旧不依赖数据库，纯逻辑可在 JVM 单测里钉住回落顺序。
     */
    suspend fun readIndex(get: suspend (String) -> String?): Int {
        val raw = get(KEY) ?: get(LEGACY_GROUP_KEY)
        return raw?.toIntOrNull() ?: 0
    }

    /**
     * 把背景刷到某个 View 上。
     *
     * 自定义图读不出来（用户清过数据、文件损坏）时静默回落默认背景——
     * 背景是装饰，失败了不该弹错误挡住聊天。
     */
    fun applyTo(context: Context, view: View, index: Int) {
        if (index == CUSTOM_INDEX) {
            val bitmap = load(context)
            if (bitmap != null) {
                view.background = BitmapDrawable(context.resources, bitmap).apply {
                    gravity = Gravity.FILL
                }
                return
            }
        }
        runCatching { view.setBackgroundResource(resourceAt(index)) }
    }

    private fun file(context: Context): File = File(File(context.filesDir, "backgrounds"), "chat_bg.jpg")

    /**
     * 自定义背景：按屏幕宽度降采样后存成 jpg。
     *
     * 直接存原图会把几 MB 的位图塞进内存，滚动消息时很容易 OOM，
     * 而且背景只铺满一屏，留全分辨率没有意义。
     */
    fun save(context: Context, uri: Uri): Boolean = runCatching {
        val maxWidth = context.resources.displayMetrics.widthPixels.coerceAtLeast(1080)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return false

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return false

        val dest = file(context)
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        bitmap.recycle()
        true
    }.getOrDefault(false)

    fun load(context: Context): Bitmap? {
        val file = file(context)
        if (!file.exists()) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }
}
