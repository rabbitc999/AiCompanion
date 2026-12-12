package com.rabbitc.aicompanion.core.reply

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 附件占位回显判定：只拦「正文除了方括号占位什么都没说」的退化回复，
 * 不能误伤正常聊天里顺带提到占位标记的句子。纯逻辑，不碰 Android。
 */
class PlaceholderEchoTest {

    @Test
    fun `纯文件占位算回显`() {
        assertTrue(PlaceholderEcho.isEcho("[文件]"))
        assertTrue(PlaceholderEcho.isEcho("[图片]"))
    }

    @Test
    fun `带后缀的文件名占位算回显`() {
        assertTrue(PlaceholderEcho.isEcho("[积分.md]"))
        assertTrue(PlaceholderEcho.isEcho("[报告.pdf]"))
        assertTrue(PlaceholderEcho.isEcho("[总结.docx]"))
    }

    @Test
    fun `多个占位连排算回显`() {
        assertTrue(PlaceholderEcho.isEcho("[图片][文件]"))
        assertTrue(PlaceholderEcho.isEcho("[文件] [图片]"))
    }

    @Test
    fun `带空白和标点仍算回显`() {
        assertTrue(PlaceholderEcho.isEcho("  [文件]  "))
        assertTrue(PlaceholderEcho.isEcho("[文件]。"))
        assertTrue(PlaceholderEcho.isEcho("[图片]！[文件]"))
    }

    @Test
    fun `有实词的正常句子不误伤`() {
        assertFalse(PlaceholderEcho.isEcho("我把 [文件] 发你了"))
        assertFalse(PlaceholderEcho.isEcho("上面那张 [图片] 是我画的"))
        assertFalse(PlaceholderEcho.isEcho("推导写在 [积分.md] 里了，你看下"))
    }

    @Test
    fun `普通正文和空串不误伤`() {
        assertFalse(PlaceholderEcho.isEcho(""))
        assertFalse(PlaceholderEcho.isEcho("   "))
        assertFalse(PlaceholderEcho.isEcho("算出来了，n 取非负整数"))
        assertFalse(PlaceholderEcho.isEcho("www.example.com"))
    }

    @Test
    fun `非占位的方括号引用不误伤`() {
        // 去掉方括号后还有实词，说明这句话真的在表达内容
        assertFalse(PlaceholderEcho.isEcho("参见 [1] 的推导"))
        assertFalse(PlaceholderEcho.isEcho("[注意] 这里的符号要小写"))
    }

    @Test
    fun `超长方括号不当占位`() {
        val long = "[" + "文".repeat(70) + "]"
        assertFalse(PlaceholderEcho.isEcho(long))
    }

    @Test
    fun `流式半截占位不会被当成回显`() {
        // isEcho 只判完整方括号，避免半截文本触发「重生成」；不上屏交给 isEchoOrPending。
        assertFalse(PlaceholderEcho.isEcho("[文件"))
    }

    @Test
    fun `流式半截占位要提前隐藏`() {
        assertTrue(PlaceholderEcho.isEchoOrPending("["))
        assertTrue(PlaceholderEcho.isEchoOrPending("[文"))
        assertTrue(PlaceholderEcho.isEchoOrPending("[文件"))
        assertTrue(PlaceholderEcho.isEchoOrPending("[文件]"))
        assertTrue(PlaceholderEcho.isEchoOrPending("[图片][文件"))
    }

    @Test
    fun `流式正常文本不提前隐藏`() {
        assertFalse(PlaceholderEcho.isEchoOrPending("算出来了"))
        assertFalse(PlaceholderEcho.isEchoOrPending("我把 [文件] 发你了"))
        assertFalse(PlaceholderEcho.isEchoOrPending("参见 [1] 的推导"))
    }
}
