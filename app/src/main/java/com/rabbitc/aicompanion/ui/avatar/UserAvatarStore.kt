package com.rabbitc.aicompanion.ui.avatar

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.google.android.material.imageview.ShapeableImageView
import java.io.File
import java.io.FileOutputStream

/**
 * 用户自己的头像（本地自定义）。
 *
 * 选图后把图片裁成正方形、缩到 256px 存到应用私有目录 `files/avatar/user.png`，
 * 路径写进一个只存界面偏好的 SharedPreferences（不进数据库、不参与备份）。
 * 读取时按「路径 + 修改时间」缓存解码结果，避免每次绑列表都重新解码。
 */
object UserAvatarStore {

    private const val PREFS = "local_ui"
    private const val KEY_PATH = "user_avatar_path"
    private const val TARGET_SIZE = 256
    private const val FILE_NAME = "user.png"

    private var cachedBitmap: Bitmap? = null
    private var cachedStamp: String? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun file(context: Context) = File(File(context.filesDir, "avatar"), FILE_NAME)

    /** 存图路径；文件不存在时返回 null（视为使用默认头像）。 */
    fun currentPath(context: Context): String? {
        val path = prefs(context).getString(KEY_PATH, null) ?: return null
        return path.takeIf { File(it).exists() }
    }

    fun hasCustom(context: Context): Boolean = currentPath(context) != null

    /** 保存用户选的图片：裁成正方形并缩放，原图不保留。 */
    fun save(context: Context, uri: Uri): Boolean {
        val app = context.applicationContext
        return runCatching {
            val bitmap = openSquareBitmap(app, uri) ?: return false
            val dir = File(app.filesDir, "avatar").apply { mkdirs() }
            val dest = File(dir, FILE_NAME)
            FileOutputStream(dest).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            bitmap.recycle()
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

    fun invalidate() {
        cachedBitmap = null
        cachedStamp = null
    }

    /** 供列表 / 预览绑定：有自定义图就用它，否则回落到默认矢量头像。 */
    fun bind(view: ShapeableImageView, context: Context) {
        val bitmap = bitmap(context)
        if (bitmap != null) view.setImageBitmap(bitmap) else view.setImageResource(AvatarPresets.user)
    }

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

    private fun openSquareBitmap(context: Context, uri: Uri): Bitmap? =
        SquareImages.decode(context, uri, TARGET_SIZE)
}
