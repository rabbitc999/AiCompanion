package com.rabbitc.aicompanion.core.share

import android.util.Log
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64

/**
 * 接收端口：本机开一个 TCP 服务，别的设备连过来把角色 / 群聊设定推进来。
 *
 * 一个连接只发一个包，收完立刻回 [ShareProtocol.MSG_RESULT] 并断开——
 * 不做长连接、不做双向互换，比「多端同步」那套简单得多，也少一半出错的可能。
 *
 * 安全边界：
 * - 进来的包先过 [ShareProtocol.MAX_FRAME] 与版本校验；
 * - **不写任何 API Key**：角色落库时 `boundProviderId = 0`，用本机默认服务；
 * - 只写 `companions` / `conversations` / `group_members` 三张表，**碰不到 messages**。
 */
class ShareReceiver(
    private val db: AppDatabase,
    private val identity: ShareIdentity,
    private val onEvent: (String) -> Unit,
) {

    private var server: ServerSocket? = null

    fun start(): Boolean {
        if (server != null) return true
        return runCatching {
            server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(ShareProtocol.TCP_PORT))
            }
            Thread({ acceptLoop() }, "ShareReceiver").apply { isDaemon = true }.start()
            onEvent("已开启接收，端口 ${ShareProtocol.TCP_PORT}")
            true
        }.getOrElse {
            onEvent("开启接收失败：${it.message}")
            false
        }
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
    }

    private fun acceptLoop() {
        while (true) {
            val socket = try {
                server?.accept() ?: break
            } catch (e: Exception) {
                break
            }
            Thread({ handle(socket) }, "ShareReceiver-conn").apply { isDaemon = true }.start()
        }
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = READ_TIMEOUT_MS
            val input = DataInputStream(s.getInputStream())
            val output = DataOutputStream(s.getOutputStream())
            try {
                val hello = ShareProtocol.readFrame(input)
                if (hello == null || hello[0].toInt() != ShareProtocol.MSG_HELLO) {
                    ShareProtocol.writeFrame(output, ShareProtocol.result(false, "没有握手"))
                    return
                }
                val (peerName, peerId) = ShareProtocol.parseHello(hello)
                if (peerId == identity.shareId) {
                    ShareProtocol.writeFrame(output, ShareProtocol.result(false, "这是本机，不能发给自己"))
                    return
                }
                onEvent("$peerName 正在发送…")

                val push = ShareProtocol.readFrame(input)
                if (push == null || push[0].toInt() != ShareProtocol.MSG_PUSH_PACKAGE) {
                    ShareProtocol.writeFrame(output, ShareProtocol.result(false, "没有收到数据包"))
                    return
                }
                val json = ShareProtocol.readSizedString(push, 1)
                if (json == null) {
                    ShareProtocol.writeFrame(output, ShareProtocol.result(false, "数据包损坏"))
                    return
                }
                val pkg = runCatching { ShareCodec.decode(json) }.getOrElse {
                    ShareProtocol.writeFrame(output, ShareProtocol.result(false, "解析失败：${it.message}"))
                    return
                }
                if (pkg.version > SharePackage.VERSION) {
                    ShareProtocol.writeFrame(
                        output,
                        ShareProtocol.result(false, "对方版本更新（v${pkg.version}），请先升级本应用"),
                    )
                    return
                }

                // handle() 跑在普通线程上，apply() 是 suspend（要走 Room），桥一下
                val result = runBlocking { apply(pkg) }
                ShareProtocol.writeFrame(output, ShareProtocol.result(result.first, result.second))
                onEvent("已接收：${result.second}")
            } catch (e: Exception) {
                Log.w(TAG, "接收失败: ${e.message}")
                runCatching { ShareProtocol.writeFrame(output, ShareProtocol.result(false, e.message ?: "接收失败")) }
            }
        }
    }

    /**
     * 落库。**重名自动加后缀**，不覆盖本机已有角色/群——分享是「拿到一份」，
     * 不是「覆盖你的东西」，覆盖这种破坏性操作交给用户自己做。
     */
    suspend fun apply(pkg: SharePackage): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        runCatching {
            val existingNames = db.companionDao().getAll().map { it.name }.toMutableSet()
            var added = 0

            // 为了「群成员复用角色」，先把这一包里的角色都落一遍，并记住 原名 → 新 id
            val nameToId = mutableMapOf<String, Long>()

            fun uniqueName(base: String): String {
                if (base !in existingNames) return base
                var i = 2
                while ("$base($i)" in existingNames) i++
                return "$base($i)"
            }

            for (sc in pkg.companions) {
                val name = uniqueName(sc.name)
                existingNames += name
                // 对方带了性别就写进档案（没有就保持对方原始的 personalityJson 不动）
                val pj = if (sc.gender.isBlank()) {
                    sc.personalityJson
                } else {
                    com.rabbitc.aicompanion.core.relation.RelationCodec.write(
                        sc.personalityJson,
                        com.rabbitc.aicompanion.core.relation.RelationCodec
                            .read(sc.personalityJson).copy(companionGender = sc.gender),
                    )
                }
                val entity = CompanionEntity(
                    name = name,
                    personalityJson = pj,
                    relationshipStage = sc.relationshipStage,
                    // 关键：不带对方的服务绑定，用本机默认服务。API Key 因此完全不参与。
                    boundProviderId = 0,
                    avatarUri = saveAvatar(sc.avatarBase64, sc.avatarExt, "shared_"),
                )
                val id = db.companionDao().upsert(entity)
                nameToId[sc.name] = id
                added++
            }

            var groups = 0
            for (sg in pkg.groups) {
                val memberIds = mutableListOf<Pair<Long, SharedMember>>()
                for (m in sg.members.sortedBy { it.sortOrder }) {
                    // 本机已有同名角色就复用（群里同一个角色不该出现两份）
                    val existing = db.companionDao().findByName(m.name).firstOrNull()
                    val id = if (existing != null) {
                        existing.id
                    } else {
                        // 之前这里 `run { ... upsert(...) }` 漏了接返回值，
                        // id 拿到的是 Unit，后面 upsertAll 写 group_members 时整段失败，
                        // 表现就是「角色建出来了、群没建出来」。必须显式把 id 返回。
                        nameToId[m.name] ?: run {
                            val name = uniqueName(m.name)
                            existingNames += name
                            val newId = db.companionDao().upsert(
                                CompanionEntity(
                                    name = name,
                                    personalityJson = if (m.gender.isBlank()) m.personalityJson else
                                        com.rabbitc.aicompanion.core.relation.RelationCodec.write(
                                            m.personalityJson,
                                            com.rabbitc.aicompanion.core.relation.RelationCodec
                                                .read(m.personalityJson)
                                                .copy(companionGender = m.gender),
                                        ),
                                    relationshipStage = m.relationshipStage,
                                    boundProviderId = 0,
                                    avatarUri = saveAvatar(m.avatarBase64, m.avatarExt, "shared_"),
                                ),
                            )
                            nameToId[m.name] = newId
                            newId
                        }
                    }
                    memberIds += id to m
                }
                if (memberIds.isEmpty()) continue

                val title = uniqueGroupTitle(sg.title)
                val convId = db.conversationDao().upsert(
                    ConversationEntity(
                        companionId = 0,
                        title = title,
                        type = ConversationEntity.TYPE_GROUP,
                        topic = sg.topic,
                        setting = sg.setting,
                        maxRounds = sg.maxRounds.coerceIn(
                            ConversationEntity.MIN_MAX_ROUNDS,
                            ConversationEntity.MAX_ROUNDS_LIMIT,
                        ),
                    ),
                )
                val rows = memberIds.mapIndexed { index, (cid, m) ->
                    GroupMemberEntity(
                        conversationId = convId,
                        companionId = cid,
                        // 角色作用只在「主持人/常驻」里有意义，潜水/只读照搬；
                        // 但对方如果是只读，本机不该凭空多个不说话的成员，统一归成常驻
                        role = if (m.role == GroupRole.HOST) GroupRole.HOST else GroupRole.MEMBER,
                        stance = m.stance,
                        sortOrder = index,
                    )
                }
                runCatching { db.groupMemberDao().upsertAll(rows) }
                    .onFailure {
                        // 建成员失败就把这个刚建的空群删掉，别留一个没人的残群
                        runCatching { db.conversationDao().delete(convId) }
                        Log.w(TAG, "群「${sg.title}」写入失败: ${it.message}")
                    }
                    .onSuccess { groups++ }
            }

            val parts = mutableListOf<String>()
            if (added > 0) parts += "$added 个角色"
            if (groups > 0) parts += "$groups 个群聊"
            Log.i(TAG, "apply: companions=$added groups=$groups")
            val text = if (parts.isEmpty()) "收到一个空包" else "收到 " + parts.joinToString("、")
            true to text
        }.getOrElse { false to ("写入失败：${it.message}") }
    }

    /** 同名群标题加序号，避免列表里两个一模一样的名字分不清。 */
    private suspend fun uniqueGroupTitle(base: String): String {
        val groups = db.conversationDao().getByType(ConversationEntity.TYPE_GROUP)
        val names = groups.map { it.title }.toSet()
        if (base !in names) return base
        var i = 2
        while ("$base($i)" in names) i++
        return "$base($i)"
    }

    /** 头像 base64 落盘；返回文件路径（失败返回 null，用默认头像）。 */
    private fun saveAvatar(base64: String, ext: String, prefix: String): String? {
        val bytes = ShareAvatars.decodeBytes(base64) ?: return null
        return runCatching {
            val dir = File(AVATAR_DIR).apply { mkdirs() }
            val safeExt = ext.lowercase().takeIf { it in setOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
            val file = File(dir, "$prefix${System.currentTimeMillis()}_${base64.hashCode()}.$safeExt")
            file.writeBytes(bytes)
            file.absolutePath
        }.getOrNull()
    }

    /**
     * 头像目录。用绝对路径而不是 Context：这个类是纯逻辑，单测里也能跑，
     * 真实路径由 [init] 从 Application 里注入。
     */
    companion object {
        private const val TAG = "ShareReceiver"
        private const val READ_TIMEOUT_MS = 30_000

        @Volatile
        private var AVATAR_DIR: String = ""

        fun init(dir: File) {
            AVATAR_DIR = File(dir, "shared_avatars").apply { mkdirs() }.absolutePath
        }
    }
}

/**
 * 发送端：连到对方设备的接收端口，把选中的角色 / 群聊设定推过去。
 *
 * 对方地址既可以来自 UDP 发现，也可以是手填的 IP（模拟器 / 广播被路由器挡住时用）。
 */
class ShareSender(
    private val identity: ShareIdentity,
) {

    /** 返回 (成功, 对方回的消息)。 */
    suspend fun send(
        host: String,
        port: Int = ShareProtocol.TCP_PORT,
        pkg: SharePackage,
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (pkg.isEmpty) return@withContext false to "没有选中任何内容"
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = READ_TIMEOUT_MS
                val input = DataInputStream(socket.getInputStream())
                val output = DataOutputStream(socket.getOutputStream())

                ShareProtocol.writeFrame(
                    output,
                    ShareProtocol.hello(identity.displayName, identity.shareId),
                )
                ShareProtocol.writeFrame(output, ShareProtocol.pushPackage(ShareCodec.encode(pkg)))

                val reply = ShareProtocol.readFrame(input)
                    ?: return@runCatching false to "对方没有回应"
                if (reply[0].toInt() != ShareProtocol.MSG_RESULT) {
                    return@runCatching false to "对方回了意料之外的消息"
                }
                ShareProtocol.parseResult(reply)
            }
        }.getOrElse { false to ("发送失败：${it.message}") }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8000
        private const val READ_TIMEOUT_MS = 30_000
    }
}
