package com.rabbitc.aicompanion.ui.avatar

import android.content.Context
import android.graphics.Bitmap
import com.google.android.material.imageview.ShapeableImageView
import java.io.File

/**
 * 用户自己的头像（本地自定义）。
 *
 * 选图并裁剪后把 256px 方图存到应用私有目录 `files/avatar/user.png`，
 * 路径写进一个只存界面偏好的 SharedPreferences（不进数据库、不参与备份）。
 * 读取时按「路径 + 修改时间」缓存解码结果，避免每次绑列表都重新解码。
 */
object UserAvatarStore {

    private const val PREFS = "local_ui"
    private const val KEY_PATH = "user_avatar_path"
    private const val FILE_NAME = "user.png"

    private var cachedBitmap: Bitmap? = null
    private var cachedStamp: String? = null

    /**
     * prefs相关处理。
     *
     * @param context 上下文
     */
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 文件相关处理。
     *
     * @param context 上下文
     */
    private fun file(context: Context) = File(File(context.filesDir, "avatar"), FILE_NAME)

    /** 存图路径；文件不存在时返回 null（视为使用默认头像）。 */
    fun currentPath(context: Context): String? {
        val path = prefs(context).getString(KEY_PATH, null) ?: return null
        return path.takeIf { File(it).exists() }
    }

    /**
     * 是否包含Custom。
     *
     * @param context 上下文
     * @return Boolean 类型结果
     */
    fun hasCustom(context: Context): Boolean = currentPath(context) != null

    /**
     * 保存裁剪页导出的方图。裁剪页已经按用户选的区域出图，这里只搬到正式路径，
     * 不再做二次居中裁剪，否则裁剪白做了。
     */
    fun saveCropped(context: Context, croppedPath: String): Boolean {
        val app = context.applicationContext
        return runCatching {
            val source = File(croppedPath)
            if (!source.exists()) return false
            val dir = File(app.filesDir, "avatar").apply { mkdirs() }
            val dest = File(dir, FILE_NAME)
            source.copyTo(dest, overwrite = true)
            source.delete()
            prefs(app).edit().putString(KEY_PATH, dest.absolutePath).apply()
            invalidate()
            true
        }.getOrDefault(false)
    }

    /** 恢复默认（矢量人像）。 */
    fun reset(context: Context) {
        runCatching { file(context).delete() }
        prefs(context).edit().remove(KEY_PATH).apply()
        invalidate()
    }

    /** 清除全部本地数据时顺带删掉头像文件。 */
    fun clear(context: Context) = reset(context)

    /**
     * invalidate相关处理。
     */
    fun invalidate() {
        cachedBitmap = null
        cachedStamp = null
    }

    /** 供列表 / 预览绑定：有自定义图就用它，否则回落到默认矢量头像。 */
    fun bind(view: ShapeableImageView, context: Context) {
        val bitmap = bitmap(context)
        if (bitmap != null) view.setImageBitmap(bitmap) else view.setImageResource(AvatarPresets.user)
    }

    /**
     * 位图相关处理。
     *
     * @param context 上下文
     * @return Bitmap? 类型结果
     */
    private fun bitmap(context: Context): Bitmap? {
        val path = currentPath(context) ?: return null
        val stamp = "$path@${File(path).lastModified()}"
        if (stamp == cachedStamp) return cachedBitmap
        val decoded = runCatching { android.graphics.BitmapFactory.decodeFile(path) }.getOrNull()
            ?: return null
        cachedBitmap = decoded
        cachedStamp = stamp
        return decoded
    }
}
