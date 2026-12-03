package com.rabbitc.aicompanion.ui.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.android.material.imageview.ShapeableImageView
import java.io.File
import java.io.FileOutputStream

/**
 * 角色形象加载：既支持内置预设（avatarUri 存下标 "0".."3"），
 * 也支持用户自己上传的图片（avatarUri 存 "file:/data/.../c_xxx.png"）。
 *
 * 上传的图会裁成正方形缩到 256px，存进应用私有目录 `files/avatars/`，
 * 只在本机使用，不参与备份。
 */
object AvatarLoader {

    const val FILE_PREFIX = "file:"
    private const val TARGET_SIZE = 256

    private val cache = HashMap<String, Bitmap>()

    /** 统一的绑定入口：有自定义图就显示它，否则回落到预设头像。 */
    fun bind(view: ShapeableImageView, companionId: Long, avatarRef: String?) {
        val bitmap = customBitmap(avatarRef)
        if (bitmap != null) view.setImageBitmap(bitmap) else {
            view.setImageResource(AvatarPresets.resolve(companionId, avatarRef))
        }
    }

    /** 读取自定义头像文件（带按修改时间的缓存）。 */
    fun customBitmap(avatarRef: String?): Bitmap? {
        if (avatarRef.isNullOrBlank() || !avatarRef.startsWith(FILE_PREFIX)) return null
        val path = avatarRef.removePrefix(FILE_PREFIX)
        val file = File(path)
        if (!file.exists()) return null
        val key = "$path@${file.lastModified()}"
        cache[key]?.let { return it }
        val decoded = runCatching { BitmapFactory.decodeFile(path) }.getOrNull() ?: return null
        cache.keys.filter { it.startsWith("$path@") }.forEach { cache.remove(it) }
        cache[key] = decoded
        return decoded
    }

    /** 保存用户上传的头像，返回可直接写进 avatarUri 的引用。 */
    fun save(context: Context, uri: Uri): String? {
        val app = context.applicationContext
        return runCatching {
            val bitmap = SquareImages.decode(app, uri, TARGET_SIZE) ?: return null
            val dir = File(app.filesDir, "avatars").apply { mkdirs() }
            val dest = File(dir, "c_${System.currentTimeMillis()}.png")
            FileOutputStream(dest).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            FILE_PREFIX + dest.absolutePath
        }.getOrNull()
    }

    /** 删除某个自定义头像文件（换成预设或角色被删除时调用）。 */
    fun deleteFile(avatarRef: String?) {
        if (avatarRef.isNullOrBlank() || !avatarRef.startsWith(FILE_PREFIX)) return
        val path = avatarRef.removePrefix(FILE_PREFIX)
        runCatching { File(path).delete() }
        cache.keys.filter { it.startsWith("$path@") }.forEach { cache.remove(it) }
    }
}
