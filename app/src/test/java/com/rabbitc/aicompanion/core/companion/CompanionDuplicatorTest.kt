package com.rabbitc.aicompanion.core.companion

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 复制角色的口径测试。
 *
 * 产品判断（AGENTS.md §3）：一个角色只有一段单聊，想重开就复制角色。
 * 复制页默认继承原角色的名字 / 关系类型，用户可以改；记忆是否带走由开关决定；
 * 聊天消息永远不带。这些断言防止「复制」被做成「整个存档克隆」。
 */
class CompanionDuplicatorTest {

    private fun source() = CompanionEntity(
        id = 7,
        name = "小糖果",
        avatarUri = "file:/data/avatars/c_1.png",
        personalityJson = """
            {"styles":["温柔"],"longDoc":"世界观设定","relationKind":"LOVER",
             "affinity":88,"roleplay":"我们是恋人","companionGender":"女","userGender":"男"}
        """.trimIndent(),
        boundProviderId = 42,
        createdAt = 1_700_000_000_000,
        updatedAt = 1_700_000_000_000,
        pinned = true,
        unreadCount = 3,
        hidden = true,
    )

    private fun options(
        kind: RelationKind = RelationKind.LOVER,
        copyMemory: Boolean = true,
    ) = CompanionDuplicator.DuplicateOptions("小糖果 副本", kind, copyMemory)

    @Test
    fun `copy inherits the kind and genders`() {
        val fresh = CompanionDuplicator.buildCopy(source(), options(), now = 2_000_000_000_000)
        val relation = RelationCodec.read(fresh.personalityJson)

        assertEquals(RelationKind.LOVER, relation.kind)
        assertEquals("女", relation.companionGender)
        assertEquals("男", relation.userGender)
        assertFalse("好感度字段不应留在复制后的角色里", fresh.personalityJson.contains("affinity"))
    }

    @Test
    fun `copy applies user edit to kind`() {
        val fresh = CompanionDuplicator.buildCopy(
            source(),
            options(kind = RelationKind.BESTIE),
            now = 2_000_000_000_000,
        )
        val relation = RelationCodec.read(fresh.personalityJson)

        assertEquals(RelationKind.BESTIE, relation.kind)
        assertEquals("女", relation.companionGender)
    }

    @Test
    fun `copy keeps the persona and provider but resets list state`() {
        val fresh = CompanionDuplicator.buildCopy(source(), options(), now = 2_000_000_000_000)

        assertEquals(0L, fresh.id)
        assertEquals("小糖果 副本", fresh.name)
        assertEquals("file:/data/avatars/c_1.png", fresh.avatarUri)
        assertEquals(42L, fresh.boundProviderId)
        assertTrue(fresh.personalityJson.contains("\"温柔\""))
        assertTrue(fresh.personalityJson.contains("世界观设定"))

        assertEquals(2_000_000_000_000, fresh.createdAt)
        assertEquals(2_000_000_000_000, fresh.updatedAt)
        assertFalse(fresh.pinned)
        assertEquals(0, fresh.unreadCount)
        assertFalse(fresh.hidden)
    }

    @Test
    fun `copy clears obsolete hidden state`() {
        val withObsolete = source().copy(
            personalityJson = """
                {"relationKind":"LOVER","affinity":80,
                 "relationCooldownTarget":"FRIEND","relationCooldownTurns":2}
            """.trimIndent(),
        )
        val fresh = CompanionDuplicator.buildCopy(withObsolete, options(), now = 2_000_000_000_000)

        assertFalse(fresh.personalityJson.contains("relationCooldown"))
        assertFalse(fresh.personalityJson.contains("affinity"))
    }

    @Test
    fun `copy rewrites only the relation fields`() {
        val source = source()
        val fresh = CompanionDuplicator.buildCopy(source, options(), now = 2_000_000_000_000)

        assertTrue(fresh.personalityJson.contains("\"styles\":[\"温柔\"]"))
        assertTrue("原扮演资料保留", fresh.personalityJson.contains("世界观设定"))
        assertTrue("老 roleplay 字段并入 longDoc 不丢字", fresh.personalityJson.contains("我们是恋人"))
        assertFalse("旧 roleplay 键应已清理", fresh.personalityJson.contains("\"roleplay\""))
        assertEquals(RelationKind.LOVER, RelationCodec.read(source.personalityJson).kind)
    }

    @Test
    fun `memory copy carries summary and cursor together`() {
        val conv = ConversationEntity(
            id = 3, companionId = 7, summary = "她记得那天下雨", summaryCursor = 42,
        )
        val copy = CompanionDuplicator.buildMemoryCopy(
            sourceConversation = conv,
            sourceMemories = emptyList(),
            sourceInsights = emptyList(),
            targetCompanionId = 9,
            targetName = "小糖果 副本",
            now = 2_000_000_000_000,
        )

        assertEquals(0L, copy.conversation.id)
        assertEquals(9L, copy.conversation.companionId)
        assertEquals("她记得那天下雨", copy.conversation.summary)
        // 游标必须原样带走，否则下次滚动会把旧对话摘要回来盖掉刚复制的记忆
        assertEquals(42, copy.conversation.summaryCursor)
    }

    @Test
    fun `memory copy remaps ids and clears message references`() {
        val memories = listOf(
            MemoryEntity(id = 11, companionId = 7, content = "喜欢猫", supersedesId = 0, supersededBy = 12, sourceMessageId = 100),
            MemoryEntity(id = 12, companionId = 7, content = "喜欢狗", supersedesId = 11, supersededBy = 0, sourceMessageId = 101),
        )
        val remapped = CompanionDuplicator.remapMemories(memories, listOf(21L, 22L), 9L)

        assertEquals(21L, remapped[0].id)
        assertEquals(9L, remapped[0].companionId)
        assertEquals(0L, remapped[0].supersedesId)
        assertEquals(22L, remapped[0].supersededBy)
        assertEquals(0L, remapped[0].sourceMessageId)

        assertEquals(22L, remapped[1].id)
        assertEquals(21L, remapped[1].supersedesId)
        assertEquals(0L, remapped[1].supersededBy)
        assertEquals(0L, remapped[1].sourceMessageId)
    }

    @Test
    fun `memory copy re-keys insights`() {
        val insight = SoulInsightEntity(id = 5, companionId = 7, dimension = "沟通方式", description = "直来直去")
        val copy = CompanionDuplicator.buildMemoryCopy(
            sourceConversation = null,
            sourceMemories = emptyList(),
            sourceInsights = listOf(insight),
            targetCompanionId = 9,
            targetName = "副本",
            now = 2_000_000_000_000,
        )

        assertEquals("", copy.conversation.summary)
        assertEquals(0, copy.conversation.summaryCursor)
        assertEquals(0L, copy.insights[0].id)
        assertEquals(9L, copy.insights[0].companionId)
    }
}
