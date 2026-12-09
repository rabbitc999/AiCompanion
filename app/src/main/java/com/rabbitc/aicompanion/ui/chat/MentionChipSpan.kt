package com.rabbitc.aicompanion.ui.chat

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ReplacementSpan

/**
 * 群聊消息里 @提及 的标签样式：圆角 + 半透明灰底 + 白字。
 *
 * 用 [ReplacementSpan] 自己画背景，是因为系统 [android.text.style.BackgroundColorSpan]
 * 只能画方角实心块，没法做圆角，也没法让底色透出气泡颜色。
 * 灰底带透明度后，蓝色气泡 / 白色气泡上都能看清白字，又不会是一块死板的实心色。
 */
class MentionChipSpan(
    private val bgColor: Int,
    private val radiusPx: Float,
    private val padXPx: Float,
    private val padYPx: Float,
) : ReplacementSpan() {

    override fun getSize(
        paint: Paint,
        text: CharSequence,
        start: Int,
        end: Int,
        fm: Paint.FontMetricsInt?,
    ): Int = (paint.measureText(text, start, end) + padXPx * 2).toInt()

    override fun draw(
        canvas: Canvas,
        text: CharSequence,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint,
    ) {
        val textW = paint.measureText(text, start, end)
        val rect = RectF(
            x,
            top + padYPx,
            x + textW + padXPx * 2,
            bottom - padYPx,
        )
        val oldColor = paint.color
        paint.color = bgColor
        canvas.drawRoundRect(rect, radiusPx, radiusPx, paint)
        paint.color = Color.WHITE
        canvas.drawText(text, start, end, x + padXPx, y.toFloat(), paint)
        paint.color = oldColor
    }

    companion object {
        /** 半透明中性灰：#B0000000 左右，透出底下气泡色，白字仍清晰。 */
        private const val BG = 0x99000000.toInt()

        fun apply(text: String): CharSequence {
            if (!text.contains('@') && !text.contains('＠')) return text
            val sp = SpannableString(text)
            Regex("[@＠]([\\p{L}\\p{N}_]{1,20})").findAll(text).forEach { match ->
                val s = match.range.first
                val e = match.range.last + 1
                sp.setSpan(
                    MentionChipSpan(BG, 8f, 8f, 2f),
                    s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            return sp
        }
    }
}
