package com.rabbitc.aicompanion.core.companion

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.relation.Affinity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 复制角色的口径测试。
 *
 * 产品判断（AGENTS.md §5）：一个角色只有一段单聊，想重开就复制角色。
 * 副本是「同一个人、从头认识」——人设照搬，进度清零。
 * 这些断言就是为了防止以后有人把「复制」做成「存档复制」。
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
        relationshipStage = "稳定",
        boundProviderId = 42,
        createdAt = 1_700_000_000_000,
        updatedAt = 1_700_000_000_000,
        pinned = true,
        unreadCount = 3,
        hidden = true,
    )

    @Test
    fun `copy starts from the initial affinity but keeps the relationship kind`() {
        val fresh = CompanionDuplicator.freshCopy(source(), "小糖果 副本", now = 2_000_000_000_000)
        val relation = RelationCodec.read(fresh.personalityJson)

        // 好感度回初始：副本不该继承「已经聊到 88」的关系进度
        assertEquals(Affinity.DEFAULT, relation.affinity)
        // 关系类型是设定不是进度，原样保留
        assertEquals(RelationKind.LOVER, relation.kind)
        assertEquals("我们是恋人", relation.roleplay)
        assertEquals("女", relation.companionGender)
        assertEquals("男", relation.userGender)
    }

    @Test
    fun `copy keeps the persona and provider but resets list state`() {
        val fresh = CompanionDuplicator.freshCopy(source(), "小糖果 副本", now = 2_000_000_000_000)

        assertEquals(0L, fresh.id)
        assertEquals("小糖果 副本", fresh.name)
        assertEquals("file:/data/avatars/c_1.png", fresh.avatarUri)
        assertEquals(42L, fresh.boundProviderId)
        // 人格标签等非关系字段不能被复制时弄丢
        assertTrue(fresh.personalityJson.contains("\"温柔\""))
        assertTrue(fresh.personalityJson.contains("世界观设定"))

        assertEquals(CompanionDuplicator.FRESH_STAGE, fresh.relationshipStage)
        assertEquals(2_000_000_000_000, fresh.createdAt)
        assertEquals(2_000_000_000_000, fresh.updatedAt)
        // 置顶 / 未读 / 隐藏属于上一段关系，不带进副本
        assertFalse(fresh.pinned)
        assertEquals(0, fresh.unreadCount)
        assertFalse(fresh.hidden)
    }

    @Test
    fun `copy rewrites only the relation fields`() {
        val source = source()
        val fresh = CompanionDuplicator.freshCopy(source, "副本", now = 2_000_000_000_000)

        // 关系字段变了……
        assertNotEquals(source.personalityJson, fresh.personalityJson)
        // ……但除关系外的字段原样保留（styles / longDoc 不能消失）
        assertTrue(fresh.personalityJson.contains("\"styles\":[\"温柔\"]"))
        assertTrue(fresh.personalityJson.contains("\"longDoc\":\"世界观设定\""))
        // 源实体不被改动
        assertEquals("稳定", source.relationshipStage)
        assertEquals(88, RelationCodec.read(source.personalityJson).affinity)
    }
}
