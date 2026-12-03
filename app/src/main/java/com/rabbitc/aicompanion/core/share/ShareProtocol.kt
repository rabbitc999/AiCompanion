package com.rabbitc.aicompanion.core.share

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets

/**
 * 局域网角色分享协议（纯 Kotlin，能在 JVM 单测里跑）。
 *
 * 帧格式与 MetroAndroid 的多端同步一致，方便复用经验与工具：
 * ```
 * [4 字节小端长度][payload]，payload[0] 是消息类型
 * ```
 *
 * 消息类型：
 * | 值 | 名称 | 方向 | 载荷 |
 * |:--|:--|:--|:--|
 * | 0x01 | Discovery | 双向 | `AIC_DISCOVER|<tcp端口>|<设备名>`（UDP 广播） |
 * | 0x02 | Hello | 发送方→接收方 | `[2字节名长][名][2字节ID长][ID]` |
 * | 0x03 | PushPackage | 发送方→接收方 | `[4字节 JSON 长度][JSON]` |
 * | 0x04 | Result | 接收方→发送方 | `[1字节成功][2字节消息长][消息]` |
 * | 0x05 | Ping / 0x06 Pong / 0x07 Bye | 双向 | 空 |
 *
 * **安全边界（写在协议层，不能靠调用方自觉）**：
 * - 包里**没有 API Key**：角色不带 `boundProviderId`，服务表整个不传；
 * - 包里**没有消息记录**：只传角色设定与群聊设定；
 * - 单个帧上限 [MAX_FRAME]，防止对端发个畸形长度把内存吃光。
 */
object ShareProtocol {

    /** 单帧上限：角色包再怎么大也不该超过这个。 */
    const val MAX_FRAME = 16 * 1024 * 1024

    /** TCP 交换端口。 */
    const val TCP_PORT = 28300

    /** UDP 发现端口。 */
    const val UDP_PORT = 28301

    /** UDP 报文前缀：用来区分别的 App 的广播。 */
    const val DISCOVER_PREFIX = "AIC_DISCOVER"

    const val MSG_DISCOVERY = 0x01
    const val MSG_HELLO = 0x02
    const val MSG_PUSH_PACKAGE = 0x03
    const val MSG_RESULT = 0x04
    const val MSG_PING = 0x05
    const val MSG_PONG = 0x06
    const val MSG_BYE = 0x07

    // ---------------------------------------------------------------- 帧

    /** 读一帧，返回 payload（含类型字节）；连接断开返回 null。 */
    @JvmStatic
    @Throws(IOException::class)
    fun readFrame(input: DataInputStream): ByteArray? {
        val header = ByteArray(4)
        if (!readExact(input, header, 4)) return null
        val length = (header[0].toInt() and 0xFF) or
            ((header[1].toInt() and 0xFF) shl 8) or
            ((header[2].toInt() and 0xFF) shl 16) or
            ((header[3].toInt() and 0xFF) shl 24)
        if (length <= 0 || length > MAX_FRAME) return null
        val payload = ByteArray(length)
        if (!readExact(input, payload, length)) return null
        return payload
    }

    @JvmStatic
    @Throws(IOException::class)
    fun writeFrame(output: DataOutputStream, payload: ByteArray) {
        output.writeByte(payload.size and 0xFF)
        output.writeByte((payload.size shr 8) and 0xFF)
        output.writeByte((payload.size shr 16) and 0xFF)
        output.writeByte((payload.size shr 24) and 0xFF)
        output.write(payload)
        output.flush()
    }

    private fun readExact(input: InputStream, buffer: ByteArray, count: Int): Boolean {
        var offset = 0
        while (offset < count) {
            val read = input.read(buffer, offset, count - offset)
            if (read == -1) return false
            offset += read
        }
        return true
    }

    // ---------------------------------------------------------------- 组包

    /** `[0x02][2字节名长][名][2字节 ID 长][ID]` */
    @JvmStatic
    fun hello(deviceName: String, shareId: String): ByteArray {
        val name = deviceName.toByteArray(StandardCharsets.UTF_8)
        val id = shareId.toByteArray(StandardCharsets.UTF_8)
        val body = ByteArray(1 + 2 + name.size + 2 + id.size)
        body[0] = MSG_HELLO.toByte()
        putShort(body, 1, name.size)
        System.arraycopy(name, 0, body, 3, name.size)
        val idOffset = 3 + name.size
        putShort(body, idOffset, id.size)
        System.arraycopy(id, 0, body, idOffset + 2, id.size)
        return body
    }

    /** `[0x03][4字节长度][JSON]` */
    @JvmStatic
    fun pushPackage(json: String): ByteArray {
        val raw = json.toByteArray(StandardCharsets.UTF_8)
        val body = ByteArray(1 + 4 + raw.size)
        body[0] = MSG_PUSH_PACKAGE.toByte()
        putInt(body, 1, raw.size)
        System.arraycopy(raw, 0, body, 5, raw.size)
        return body
    }

    /** `[0x04][1字节成功][2字节消息长][消息]` */
    @JvmStatic
    fun result(success: Boolean, message: String): ByteArray {
        val raw = message.toByteArray(StandardCharsets.UTF_8)
        val body = ByteArray(1 + 1 + 2 + raw.size)
        body[0] = MSG_RESULT.toByte()
        body[1] = if (success) 1 else 0
        putShort(body, 2, raw.size)
        System.arraycopy(raw, 0, body, 4, raw.size)
        return body
    }

    @JvmStatic
    fun ping(): ByteArray = byteArrayOf(MSG_PING.toByte())

    @JvmStatic
    fun bye(): ByteArray = byteArrayOf(MSG_BYE.toByte())

    // ---------------------------------------------------------------- 读字段

    /** 读「2字节长度 + UTF-8」，越界返回空串。 */
    @JvmStatic
    fun readShortString(body: ByteArray, offset: Int): String {
        if (body.size < offset + 2) return ""
        val len = (body[offset].toInt() and 0xFF) or ((body[offset + 1].toInt() and 0xFF) shl 8)
        val start = offset + 2
        if (len <= 0 || body.size < start + len) return ""
        return String(body, start, len, StandardCharsets.UTF_8)
    }

    /** 读「4字节长度 + UTF-8」，越界返回 null。 */
    @JvmStatic
    fun readSizedString(body: ByteArray, offset: Int): String? {
        if (body.size < offset + 4) return null
        val len = (body[offset].toInt() and 0xFF) or
            ((body[offset + 1].toInt() and 0xFF) shl 8) or
            ((body[offset + 2].toInt() and 0xFF) shl 16) or
            ((body[offset + 3].toInt() and 0xFF) shl 24)
        val start = offset + 4
        if (len < 0 || body.size < start + len) return null
        return String(body, start, len, StandardCharsets.UTF_8)
    }

    /** 解析 HELLO，返回 (设备名, 分享 ID)。 */
    @JvmStatic
    fun parseHello(body: ByteArray): Pair<String, String> {
        val name = readShortString(body, 1)
        val idOffset = 1 + 2 + name.toByteArray(StandardCharsets.UTF_8).size
        val id = readShortString(body, idOffset)
        return name to id
    }

    /** 解析 RESULT，返回 (成功, 消息)。 */
    @JvmStatic
    fun parseResult(body: ByteArray): Pair<Boolean, String> {
        if (body.size < 4) return false to ""
        val ok = body[1].toInt() == 1
        return ok to readShortString(body, 2)
    }

    // ---------------------------------------------------------------- UDP 报文

    /** `AIC_DISCOVER|<tcp端口>|<设备名>|<分享ID>` */
    @JvmStatic
    fun discoveryPacket(port: Int, deviceName: String, shareId: String): String =
        "$DISCOVER_PREFIX|$port|$deviceName|$shareId"

    /** 解析发现报文；不认识的返回 null。 */
    @JvmStatic
    fun parseDiscovery(text: String): Discovery? {
        if (!text.startsWith("$DISCOVER_PREFIX|")) return null
        val parts = text.split("|")
        if (parts.size < 4) return null
        val port = parts[1].toIntOrNull() ?: return null
        return Discovery(port = port, deviceName = parts[2], shareId = parts[3])
    }

    data class Discovery(val port: Int, val deviceName: String, val shareId: String)

    private fun putShort(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun putInt(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value shr 8) and 0xFF).toByte()
        target[offset + 2] = ((value shr 16) and 0xFF).toByte()
        target[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }
}
