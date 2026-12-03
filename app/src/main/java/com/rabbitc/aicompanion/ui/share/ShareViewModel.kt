package com.rabbitc.aicompanion.ui.share

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.share.ShareDiscovery
import com.rabbitc.aicompanion.core.share.ShareIdentity
import com.rabbitc.aicompanion.core.share.SharePackage
import com.rabbitc.aicompanion.core.share.SharePacker
import com.rabbitc.aicompanion.core.share.SharePeer
import com.rabbitc.aicompanion.core.share.ShareReceiver
import com.rabbitc.aicompanion.core.share.ShareSender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 分享页的 ViewModel：身份、发现、收发、选择。
 *
 * 两端角色对称——只要这一页开着，就同时在**广播自己**和**接收别人**，
 * 所以两台手机各自打开这一页就能互相看见，不需要谁先当服务端。
 */
class ShareViewModel(app: Application) : AndroidViewModel(app) {

    private val db = AppDatabase.get(app)
    private val identity = ShareIdentity(app)
    private val sender = ShareSender(identity)

    private val discovery = ShareDiscovery(
        scope = viewModelScope,
        displayName = { identity.displayName },
        selfId = { identity.shareId },
    )

    private val receiver = ShareReceiver(db, identity) { line -> log(line) }

    data class State(
        val myName: String = "",
        val myId: String = "",
        val myIp: String = "",
        val receiving: Boolean = false,
        val peers: List<SharePeer> = emptyList(),
        val companions: List<CompanionEntity> = emptyList(),
        val groups: List<ConversationEntity> = emptyList(),
        /** 勾选的角色 id。 */
        val pickedCompanions: Set<Long> = emptySet(),
        /** 勾选的群 id。 */
        val pickedGroups: Set<Long> = emptySet(),
        /** 当前选中的目标设备（手动连接时是手填 IP）。 */
        val target: SharePeer? = null,
        val sending: Boolean = false,
        val log: List<String> = emptyList(),
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var pollJob: Job? = null

    init {
        ShareReceiver.init(File(app.filesDir, "share"))
        _state.value = _state.value.copy(
            myName = identity.displayName,
            myId = identity.shareId,
            myIp = ShareDiscovery.localIpv4() ?: "没有连到局域网",
        )
        refreshChoices()
        // 发现 + 接收默认就开：打开这一页就该「能被看见、也能收」
        discovery.start()
        receiver.start()
        _state.value = _state.value.copy(receiving = true)
        pollJob = viewModelScope.launch {
            while (isActive) {
                val peers = discovery.peers()
                val current = _state.value.target
                _state.value = _state.value.copy(
                    peers = peers,
                    // 选中的设备掉线了就取消选择，免得按钮指着一个已经不在的地方
                    target = current?.let { t -> peers.firstOrNull { it.shareId == t.shareId } ?: t },
                )
                delay(1000)
            }
        }
    }

    // ---------------------------------------------------------------- 身份

    fun setName(name: String) {
        val clean = name.trim().take(ShareIdentity.MAX_NAME)
        if (clean.isBlank()) return
        identity.displayName = clean
        _state.value = _state.value.copy(myName = clean)
    }

    fun setReceiving(enabled: Boolean) {
        if (enabled) {
            receiver.start()
            discovery.start()
        } else {
            receiver.stop()
            discovery.stop()
        }
        _state.value = _state.value.copy(receiving = enabled)
        log(if (enabled) "已开启接收" else "已关闭接收（别人发不进来了）")
    }

    // ---------------------------------------------------------------- 选择

    fun toggleCompanion(id: Long) {
        val picked = _state.value.pickedCompanions.toMutableSet()
        if (!picked.add(id)) picked.remove(id)
        _state.value = _state.value.copy(pickedCompanions = picked)
    }

    fun toggleGroup(id: Long) {
        val picked = _state.value.pickedGroups.toMutableSet()
        if (!picked.add(id)) picked.remove(id)
        _state.value = _state.value.copy(pickedGroups = picked)
    }

    fun selectPeer(peer: SharePeer) {
        _state.value = _state.value.copy(target = peer)
    }

    fun selectManual(host: String, port: Int): Boolean {
        if (host.isBlank() || port !in 1..65535) return false
        _state.value = _state.value.copy(
            target = SharePeer(
                shareId = "manual-$host-$port",
                displayName = "$host:$port",
                address = host,
                port = port,
            ),
        )
        log("目标设为 $host:$port")
        return true
    }

    // ---------------------------------------------------------------- 发送

    fun send() {
        val s = _state.value
        val target = s.target ?: return
        if (s.sending) return
        if (s.pickedCompanions.isEmpty() && s.pickedGroups.isEmpty()) {
            log("先勾选要分享的角色或群聊")
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(sending = true)
            val pkg: SharePackage = withContext(Dispatchers.IO) {
                SharePacker.pack(db, identity, s.pickedCompanions.toList(), s.pickedGroups.toList())
            }
            if (pkg.isEmpty) {
                log("没有可分享的内容")
                _state.value = _state.value.copy(sending = false)
                return@launch
            }
            log("正在发给 ${target.displayName}（${pkg.summary()}）…")
            val (ok, msg) = sender.send(target.address, target.port, pkg)
            log((if (ok) "✅ " else "❌ ") + msg)
            _state.value = _state.value.copy(sending = false)
        }
    }

    // ---------------------------------------------------------------- 内部

    private fun refreshChoices() {
        viewModelScope.launch {
            val choices = withContext(Dispatchers.IO) { SharePacker.collectChoices(db) }
            _state.value = _state.value.copy(
                companions = choices.companions,
                groups = choices.groups,
            )
        }
    }

    /** 收端写完数据后提示刷新列表（对方可能刚发来新角色）。 */
    fun onImported() {
        refreshChoices()
    }

    private fun log(line: String) {
        _state.value = _state.value.copy(log = (_state.value.log + line).takeLast(30))
    }

    override fun onCleared() {
        pollJob?.cancel()
        discovery.stop()
        receiver.stop()
        super.onCleared()
    }
}
