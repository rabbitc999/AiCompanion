package com.rabbitc.aicompanion.core.context

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.files.FileDoc
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模型文件解析：附件以服务商 file_id 进入消息，而不是本地抽出来的正文。
 *
 * 历史也要带 file_id，否则用户第二轮追问同一份文档时模型已经「忘了」。
 */
class RemoteFilePromptTest {

    private fun companion() = CompanionEntity(id = 1, name = "小雪", personalityJson = "{}")

    private fun msg(id: Long, role: String, content: String, attachments: String = "") =
        MessageEntity(
            id = id,
            conversationId = 1,
            role = role,
            content = content,
            attachmentIds = attachments,
            createdAt = id,
        )

    @Test
    fun `current remote file goes as file block and skips local text`() {
        val plan = DshContext.assemble(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
            relationLocked = false,
            history = emptyList(),
            current = msg(9, "user", "总结这份报告"),
            currentFiles = listOf(
                FileDoc(name = "报告.pdf", text = "", kind = FileDoc.Kind.PDF, remoteFileId = "file-9"),
            ),
        )

        val current = plan.messages.last()
        assertTrue(current.fileIds.contains("file-9"))
        assertTrue(current.content.contains("服务商解析"))
    }

    @Test
    fun `history attachments keep their remote file id`() {
        val plan = DshContext.assemble(
            companion = companion(),
            memories = emptyList(),
            insights = emptyList(),
            relationLocked = false,
            history = listOf(
                msg(1, "user", "看这份", attachments = "7"),
                msg(2, "assistant", "好"),
            ),
            current = msg(3, "user", "再说说第二页"),
            attachmentFileIds = mapOf(7L to "file-7"),
        )

        assertTrue(plan.messages[1].fileIds.contains("file-7"))
    }
}
