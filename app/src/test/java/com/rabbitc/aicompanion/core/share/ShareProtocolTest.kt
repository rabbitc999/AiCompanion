package com.rabbitc.aicompanion.core.share

import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分享协议与序列化的硬边界测试。
 *
 * 这里钉死的是**安全承诺**，不是普通功能：
 * - 分享包里绝不能出现 API Key / 服务绑定；
 * - 绝不能出现消息记录；
 * - 畸形帧不能被解出来。
 *
 * 改 SharePackage / ShareCodec / ShareProtocol 之前先读这组断言。
 */
class ShareProtocolTest {

    // ---------------------------------------------------------------- 协议帧

    @Test
    fun `hello round-trips name and share id`() {
        val body = ShareProtocol.hello("我的手机", "abc123def456")
        assertEquals(ShareProtocol.MSG_HELLO, body[0].toInt())
        val (name, id) = ShareProtocol.parseHello(body)
        assertEquals("我的手机", name)
        assertEquals("abc123def456", id)
    }

    @Test
    fun `hello survives empty id`() {
        val (name, id) = ShareProtocol.parseHello(ShareProtocol.hello("甲", ""))
        assertEquals("甲", name)
        assertEquals("", id)
    }

    @Test
    fun `push package round-trips json`() {
        val json = """{"version":1,"senderName":"甲"}"""
        val body = ShareProtocol.pushPackage(json)
        assertEquals(ShareProtocol.MSG_PUSH_PACKAGE, body[0].toInt())
        assertEquals(json, ShareProtocol.readSizedString(body, 1))
    }

    @Test
    fun `result round-trips success and message`() {
        val ok = ShareProtocol.result(true, "收到 3 个角色")
        assertEquals(true to "收到 3 个角色", ShareProtocol.parseResult(ok))

        val bad = ShareProtocol.result(false, "版本不符")
        assertEquals(false to "版本不符", ShareProtocol.parseResult(bad))
    }

    @Test
    fun `readSizedString returns null on truncated payload`() {
        val body = ShareProtocol.pushPackage("hello")
        // 把长度字段改大，模拟恶意/损坏的包
        body[4] = 0xFF.toByte()
        assertNull(ShareProtocol.readSizedString(body, 1))
    }

    @Test
    fun `discovery packet round-trips`() {
        val text = ShareProtocol.discoveryPacket(28300, "客厅的手机", "id-1")
        val parsed = ShareProtocol.parseDiscovery(text)
        assertNotNull(parsed)
        assertEquals(28300, parsed!!.port)
        assertEquals("客厅的手机", parsed.deviceName)
        assertEquals("id-1", parsed.shareId)
    }

    @Test
    fun `discovery ignores foreign packets`() {
        assertNull(ShareProtocol.parseDiscovery("METRO_DISCOVER_REQ"))
        assertNull(ShareProtocol.parseDiscovery("AIC_DISCOVER|notaport|名|id"))
        assertNull(ShareProtocol.parseDiscovery("AIC_DISCOVER|28300|名"))
    }

    // ---------------------------------------------------------------- 安全边界

    @Test
    fun `shared companion never carries provider binding`() {
        val companion = CompanionEntity(
            id = 7,
            name = "小满",
            personalityJson = """{"styles":["温柔"]}""",
            relationshipStage = "亲密",
            boundProviderId = 42, // 本机绑着某个服务
        )
        val shared = ShareCodec.toShared(companion)
        val json = ShareCodec.encode(SharePackage(companions = listOf(shared)))

        // 序列化后的 JSON 里不能出现任何服务绑定字段
        assertFalse("包里有 provider 字样：$json", json.contains("provider", ignoreCase = true))
        assertFalse(json.contains("42\""))
        // 人格设定要带过去
        assertTrue(json.contains("温柔"))
    }

    @Test
    fun `share package has no message field at all`() {
        val shared = ShareCodec.toShared(CompanionEntity(name = "阿砚"))
        val json = ShareCodec.encode(SharePackage(companions = listOf(shared)))
        // 「消息」类字段一个都不该有
        for (forbidden in listOf("messages", "attachments", "content\"", "chatHistory")) {
            assertFalse("包里出现了 $forbidden：$json", json.contains(forbidden))
        }
    }

    @Test
    fun `group carries setting and stance but no messages`() {
        val conv = ConversationEntity(
            id = 3,
            companionId = 0,
            title = "验收群",
            type = ConversationEntity.TYPE_GROUP,
            topic = "周末怎么过",
            setting = "周一早上的办公室",
            maxRounds = 9,
        )
        val members = listOf(
            GroupMemberEntity(conversationId = 3, companionId = 1, role = GroupRole.HOST, stance = "我负责挑刺", sortOrder = 0),
            GroupMemberEntity(conversationId = 3, companionId = 2, role = GroupRole.MEMBER, stance = "我接住情绪", sortOrder = 1),
        )
        val companions = mapOf(
            1L to CompanionEntity(id = 1, name = "阿砚", boundProviderId = 9),
            2L to CompanionEntity(id = 2, name = "小满"),
        )

        val group = ShareCodec.toSharedGroup(conv, members, companions)
        assertEquals("验收群", group.title)
        assertEquals("周一早上的办公室", group.setting)
        assertEquals(9, group.maxRounds)
        assertEquals(2, group.members.size)
        assertEquals("我负责挑刺", group.members[0].stance)
        assertEquals(GroupRole.HOST, group.members[0].role)

        val json = ShareCodec.encode(SharePackage(groups = listOf(group)))
        assertFalse(json.contains("provider", ignoreCase = true))
        assertFalse(json.contains("messages"))
    }

    @Test
    fun `summary reads naturally`() {
        assertEquals("空", SharePackage().summary())
        assertEquals(
            "1 个角色、2 个群聊",
            SharePackage(
                companions = listOf(SharedCompanion("A")),
                groups = listOf(SharedGroup("G1"), SharedGroup("G2")),
            ).summary(),
        )
    }

    // ---------------------------------------------------------------- 头像

    @Test
    fun `avatar bytes decode rejects empty and oversized`() {
        assertNull(ShareAvatars.decodeBytes(""))
        // 造一个超过上限的：base64 长度 * 3/4 > MAX
        val oversized = java.util.Base64.getEncoder()
            .encodeToString(ByteArray(ShareAvatars.MAX_AVATAR_BYTES + 1))
        assertNull(ShareAvatars.decodeBytes(oversized))
    }

    @Test
    fun `avatar bytes decode accepts small payload`() {
        val raw = ByteArray(128) { it.toByte() }
        val b64 = java.util.Base64.getEncoder().encodeToString(raw)
        val decoded = ShareAvatars.decodeBytes(b64)
        assertNotNull(decoded)
        assertTrue(decoded!!.contentEquals(raw))
    }

    // ---------------------------------------------------------------- 解码容错

    @Test
    fun `decode tolerates unknown future fields`() {
        val json = """{"version":1,"senderName":"甲","senderId":"x","futureField":123,"companions":[]}"""
        val pkg = ShareCodec.decode(json)
        assertEquals("甲", pkg.senderName)
        assertTrue(pkg.isEmpty)
    }

    @Test
    fun `empty package reports empty`() {
        assertTrue(ShareCodec.decode(ShareCodec.encode(SharePackage())).isEmpty)
    }
}
