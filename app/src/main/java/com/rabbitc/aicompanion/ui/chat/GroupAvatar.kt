package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.avatar.AvatarPresets
import com.rabbitc.aicompanion.ui.avatar.UserAvatarStore
import java.io.File
import java.io.FileOutputStream

/**
 * 群头像拼合（AGENTS.md §11.9）。
 *
 * 第 0 张永远是用户自己的头像，后面是成员。拼法：
 * - 1 张：整张；
 * - 2 张：左上 + 右下对角两块；
 * - 3 张：上一下二；
 * - 4 张：四宫格。
 *
 * 输出 256×256 PNG 存 `filesDir/group_avatars/{conversationId}.png`，路径写回 `conversations.avatarPath`。
 * **列表里不要在 onBindViewHolder 里现场拼**：一律读缓存文件，解码走 [ImageMessages.load] 的降采样 + LruCache。
 */
object GroupAvatar {

    private const val SIZE = 256
    private const val DIR = "group_avatars"

    fun file(context: Context, conversationId: Long): File =
        File(File(context.filesDir, DIR), "$conversationId.png")

    fun cachedPath(context: Context, conversationId: Long): String? =
        file(context, conversationId).takeIf { it.exists() }?.absolutePath

    /**
     * 当前成员组合的签名：头像变了、成员变了、数量变了都会让签名变。
     * 调用方比对签名，变了才重拼，避免每次进页面都重画 PNG。
     */
    fun signature(context: Context, members: List<CompanionEntity>): String =
        (listOf("user:" + (UserAvatarStore.currentPath(context) ?: "default")) +
            members.take(3).map { "${it.id}:${it.avatarUri.orEmpty()}" }).joinToString("|")

    /**
     * 重新拼一张，返回写入的路径。
     * [members] 最多取前 3 个；连用户一共最多 4 格。
     */
    fun rebuild(context: Context, conversationId: Long, members: List<CompanionEntity>): String? {
        if (members.isEmpty()) return null
        val bitmap = compose(context, members) ?: return null
        val dest = file(context, conversationId)
        return runCatching {
            dest.parentFile?.mkdirs()
            FileOutputStream(dest).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            dest.absolutePath
        }.getOrNull()
    }

    /** 在内存里拼一张（按显示尺寸，不需要落盘）。 */
    fun compose(context: Context, members: List<CompanionEntity>, size: Int = SIZE): Bitmap {
        val tiles = buildList {
            add(userTile(context, size))
            members.take(3).forEach { add(companionTile(context, it, size)) }
        }
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val half = size / 2f

        fun cell(bmp: Bitmap?, rect: RectF) {
            if (bmp == null) {
                paint.color = 0xFFF1F2F4.toInt()
                canvas.drawRect(rect, paint)
                return
            }
            val src = centerCrop(bmp, rect.width() / rect.height())
            canvas.drawBitmap(bmp, src, rect, paint)
        }

        when (tiles.size) {
            1 -> cell(tiles[0], RectF(0f, 0f, size.toFloat(), size.toFloat()))
            2 -> {
                // 对角切：左上三角一张、右下三角一张
                val r = RectF(0f, 0f, size.toFloat(), size.toFloat())
                canvas.save()
                canvas.clipPath(Path().apply {
                    moveTo(r.left, r.top); lineTo(r.right, r.top); lineTo(r.left, r.bottom); close()
                })
                cell(tiles[0], r)
                canvas.restore()
                canvas.save()
                canvas.clipPath(Path().apply {
                    moveTo(r.right, r.top); lineTo(r.right, r.bottom); lineTo(r.left, r.bottom); close()
                })
                cell(tiles[1], r)
                canvas.restore()
                drawSeam(canvas, size, diagonal = true)
            }
            3 -> {
                cell(tiles[0], RectF(0f, 0f, size.toFloat(), half))
                cell(tiles[1], RectF(0f, half, half, size.toFloat()))
                cell(tiles[2], RectF(half, half, size.toFloat(), size.toFloat()))
                drawSeam(canvas, size, diagonal = false)
            }
            else -> {
                cell(tiles[0], RectF(0f, 0f, half, half))
                cell(tiles[1], RectF(half, 0f, size.toFloat(), half))
                cell(tiles[2], RectF(0f, half, half, size.toFloat()))
                cell(tiles[3], RectF(half, half, size.toFloat(), size.toFloat()))
                drawSeam(canvas, size, diagonal = false)
            }
        }
        return out
    }

    /** 白色细缝：四宫格看起来像 QQ 群头像那样一格一格分开。 */
    private fun drawSeam(canvas: Canvas, size: Int, diagonal: Boolean) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = size / 128f
        }
        if (diagonal) {
            canvas.drawLine(size * 0.15f, size * 0.85f, size * 0.85f, size * 0.15f, paint)
        } else {
            canvas.drawLine(size / 2f, 0f, size / 2f, size.toFloat(), paint)
            canvas.drawLine(0f, size / 2f, size.toFloat(), size / 2f, paint)
        }
    }

    private fun centerCrop(src: Bitmap, targetRatio: Float): Rect {
        val ratio = src.width.toFloat() / src.height
        return if (ratio > targetRatio) {
            val w = (src.height * targetRatio).toInt().coerceAtLeast(1)
            val left = (src.width - w) / 2
            Rect(left, 0, left + w, src.height)
        } else {
            val h = (src.width / targetRatio).toInt().coerceAtLeast(1)
            val top = (src.height - h) / 2
            Rect(0, top, src.width, top + h)
        }
    }

    private fun userTile(context: Context, size: Int): Bitmap? {
        val custom = UserAvatarStore.currentPath(context)?.let { path ->
            runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
        }
        if (custom != null) return custom
        return drawableBitmap(context, AvatarPresets.user, size)
    }

    private fun companionTile(context: Context, companion: CompanionEntity, size: Int): Bitmap? =
        AvatarLoader.customBitmap(companion.avatarUri)
            ?: drawableBitmap(context, AvatarPresets.resolve(companion.id, companion.avatarUri), size)

    /** 矢量预设头像画到 Bitmap：ItemMessage 用的 ImageView 尺寸不同，这里统一按 size 画。 */
    private fun drawableBitmap(context: Context, res: Int, size: Int): Bitmap? {
        val drawable = androidx.core.content.ContextCompat.getDrawable(context, res) ?: return null
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bmp
    }
}
