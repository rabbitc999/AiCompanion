package com.rabbitc.aicompanion.core.share

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * 局域网里的其他设备。
 *
 * 两端角色对称：**每台设备都同时在「广播自己」和「监听别人的广播」**，
 * 所以两台手机各自打开分享页就能互相看见，不需要谁先当服务端。
 */
data class SharePeer(
    val shareId: String,
    val displayName: String,
    val address: String,
    val port: Int,
    /** 最近一次收到的广播时间，用来做超时清理。 */
    val lastSeen: Long = System.currentTimeMillis(),
)

/**
 * UDP 设备发现：广播自己的 `AIC_DISCOVER` 报文，同时收别人的。
 *
 * - 每 [BROADCAST_INTERVAL_MS] 往局域网广播一次自己的名字 / 分享 ID / TCP 端口；
 * - 收到别人的广播就丢进 [peers]，超过 [PEER_TIMEOUT_MS] 没再收到就自动移除；
 * - 自己的广播也会被自己收到（某些机型会把广播回环给自己），用 [selfId] 过滤掉。
 */
class ShareDiscovery(
    private val scope: CoroutineScope,
    private val displayName: () -> String,
    private val selfId: () -> String,
) {

    private val _peers = ConcurrentHashMap<String, SharePeer>()

    /** 当前在线的其他设备（不含自己），按名字排序。 */
    fun peers(): List<SharePeer> = _peers.values
        .filter { it.shareId != selfId() }
        .filter { System.currentTimeMillis() - it.lastSeen <= PEER_TIMEOUT_MS }
        .sortedBy { it.displayName }

    private var socket: DatagramSocket? = null
    private var listenJob: Job? = null
    private var broadcastJob: Job? = null

    val isRunning: Boolean get() = socket?.isClosed == false

    /** 开始「广播 + 监听」。重复调用无副作用。 */
    fun start() {
        if (isRunning) return
        val sock = runCatching { DatagramSocket(null).apply { reuseAddress = true; broadcast = true; bind(null) } }
            .getOrElse {
                Log.w(TAG, "UDP 启动失败: ${it.message}")
                return
            }
        socket = sock
        listenJob = scope.launch(Dispatchers.IO) { listenLoop(sock) }
        broadcastJob = scope.launch(Dispatchers.IO) { broadcastLoop(sock) }
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
        listenJob?.cancel()
        broadcastJob?.cancel()
        listenJob = null
        broadcastJob = null
        _peers.clear()
    }

    private fun listenLoop(sock: DatagramSocket) {
        val buf = ByteArray(512)
        while (scope.isActive) {
            val packet = DatagramPacket(buf, buf.size)
            try {
                sock.receive(packet)
            } catch (e: Exception) {
                if (sock.isClosed) break else continue
            }
            val text = String(packet.data, 0, packet.length, StandardCharsets.UTF_8).trim()
            val info = ShareProtocol.parseDiscovery(text) ?: continue
            if (info.shareId == selfId()) continue
            val addr = packet.address?.hostAddress ?: continue
            _peers[info.shareId] = SharePeer(
                shareId = info.shareId,
                displayName = info.deviceName,
                address = addr,
                port = info.port,
            )
        }
    }

    private fun broadcastLoop(sock: DatagramSocket) {
        while (scope.isActive) {
            val payload = ShareProtocol.discoveryPacket(
                port = ShareProtocol.TCP_PORT,
                deviceName = displayName(),
                shareId = selfId(),
            ).toByteArray(StandardCharsets.UTF_8)

            // 逐个网卡的广播地址发一遍：有的设备连了 Wi-Fi 也有蜂窝，只发 255.255.255.255 不一定能到。
            for (target in broadcastTargets()) {
                runCatching {
                    sock.send(DatagramPacket(payload, payload.size, target, ShareProtocol.UDP_PORT))
                }
            }
            // 顺带扫一遍同网段：模拟器 / 某些路由器会丢广播，单播兜底（只发给已发现的 peer）
            for (peer in _peers.values) {
                runCatching {
                    val addr = InetAddress.getByName(peer.address)
                    sock.send(DatagramPacket(payload, payload.size, addr, ShareProtocol.UDP_PORT))
                }
            }
            Thread.sleep(BROADCAST_INTERVAL_MS)
        }
    }

    /** 所有网卡的广播地址 + 受限广播。 */
    private fun broadcastTargets(): Set<InetAddress> {
        val targets = Collections.newSetFromMap(ConcurrentHashMap<InetAddress, Boolean>())
        runCatching { targets += InetAddress.getByName("255.255.255.255") }
        runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.interfaceAddresses }
                .mapNotNull { it.broadcast }
                .forEach { targets += it }
        }
        return targets
    }

    companion object {
        private const val TAG = "ShareDiscovery"
        const val BROADCAST_INTERVAL_MS = 2000L

        /** 超过这个时间没再收到广播就算下线。 */
        const val PEER_TIMEOUT_MS = 8000L

        /** 取本机在局域网里的 IPv4（给页面上「我的地址」用）。 */
        fun localIpv4(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { !it.isLoopbackAddress && it.address.size == 4 && it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()
    }
}
