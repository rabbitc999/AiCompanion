package com.rabbitc.aicompanion.ui.share

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.imageview.ShapeableImageView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityShareBinding
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.share.SharePeer
import com.rabbitc.aicompanion.core.share.ShareProtocol
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.avatar.UserAvatarStore
import com.rabbitc.aicompanion.ui.chat.GroupAvatar
import com.rabbitc.aicompanion.ui.chat.ImageMessages
import kotlinx.coroutines.launch

/**
 * 分享 AI 角色（局域网）。
 *
 * 两端角色对称：每台设备都在广播自己 + 接收别人。所以两台手机各自打开这一页就能互相看见。
 * 传的是**角色 / 群聊设定**：人格、头像、群话题、世界观、立场卡。
 * **不传聊天记录、不传 API Key**（安全说明在页面上明写，也写进了 [com.rabbitc.aicompanion.core.share.SharePackage]）。
 */
class ShareActivity : AppCompatActivity() {

    private lateinit var binding: ActivityShareBinding
    private val vm: ShareViewModel by viewModels()

    private var lastRendered: ShareViewModel.State? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityShareBinding.inflate(layoutInflater)
        setContentView(binding.root)

        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }

        UserAvatarStore.bind(binding.myAvatar, this)

        binding.nameInput.setText(vm.state.value.myName)
        binding.nameInput.doAfterTextChanged { text ->
            val value = text?.toString().orEmpty()
            if (value.isNotBlank() && value != vm.state.value.myName) vm.setName(value)
        }

        binding.receiveSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked != vm.state.value.receiving) vm.setReceiving(checked)
        }

        binding.portInput.setText(ShareProtocol.TCP_PORT.toString())

        binding.btnConnectManual.setOnClickListener {
            val host = binding.ipInput.text?.toString().orEmpty().trim()
            val port = binding.portInput.text?.toString().orEmpty().trim().toIntOrNull()
                ?: ShareProtocol.TCP_PORT
            if (host.isBlank()) {
                Toast.makeText(this, "先填对方的 IP", Toast.LENGTH_SHORT).show()
            } else if (!vm.selectManual(host, port)) {
                Toast.makeText(this, "端口不对", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnSend.setOnClickListener { confirmAndSend() }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        // 键盘弹起时把 root 底部顶到输入法上方：表单滚动区收缩、底部发送按钮保持可见。
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, maxOf(bars.bottom, ime))
            insets
        }

        observe()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.collect { render(it) }
            }
        }
    }

    // ---------------------------------------------------------------- 渲染

    @SuppressLint("SetTextI18n")
    private fun render(s: ShareViewModel.State) {
        binding.myIdText.text = "分享 ID：${s.myId} · 本机 ${s.myIp}"
        binding.receiveSwitch.isChecked = s.receiving
        binding.receiveHint.text = if (s.receiving) {
            "正在接收（端口 ${ShareProtocol.TCP_PORT}）· 附近设备能看到你"
        } else {
            "已关闭：别人发不进来，你也看不见附近的设备"
        }

        renderPeers(s)
        renderCompanions(s)
        renderGroups(s)

        val picked = s.pickedCompanions.size + s.pickedGroups.size
        binding.btnSend.isEnabled = !s.sending && picked > 0 && s.target != null
        binding.btnSend.text = when {
            s.sending -> "发送中…"
            picked == 0 -> "勾选要分享的内容"
            s.target == null -> "选一个设备"
            else -> "发送给 ${s.target.displayName}"
        }

        val logText = s.log.takeIf { it.isNotEmpty() }?.joinToString("\n") ?: "还没有记录"
        binding.logView.text = logText
        lastRendered = s
    }

    private fun renderPeers(s: ShareViewModel.State) {
        binding.peerEmpty.isVisible = s.peers.isEmpty()
        binding.peerEmpty.text = if (s.receiving) {
            "正在搜索同一 Wi-Fi 下的设备…"
        } else {
            "接收已关闭，不参与搜索"
        }

        val container = binding.peerList
        val needRebuild = container.tag != s.peers.joinToString { it.shareId + it.address } + s.target?.shareId
        if (!needRebuild) return
        container.tag = s.peers.joinToString { it.shareId + it.address } + s.target?.shareId
        container.removeAllViews()
        s.peers.forEach { peer ->
            container.addView(peerRow(peer, selected = peer.shareId == s.target?.shareId))
        }
    }

    private fun peerRow(peer: SharePeer, selected: Boolean): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (6 * resources.displayMetrics.density).toInt(), 0, (6 * resources.displayMetrics.density).toInt())
        }
        val avatar = ShapeableImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) }
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            setShapeAppearanceModel(
                com.google.android.material.shape.ShapeAppearanceModel.builder(
                    this@ShareActivity, R.style.ShapeAppearance_Metro_Avatar_Small, 0,
                ).build(),
            )
            setImageResource(com.rabbitc.aicompanion.ui.avatar.AvatarPresets.resolve(peer.shareId.hashCode().toLong(), null))
        }
        val text = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            this.text = peer.displayName
            textSize = 14f
            setTextColor(getColor(R.color.qq_text))
        }
        // 注意别用 `text = ...` 的隐式 setter：外层 row 里也有个 text 叫 text，
        // apply 作用域会解析到外层变量名上，编译报「val cannot be reassigned」。
        val actionText = if (selected) "已选择" else "选它"
        val action = TextView(this)
        action.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
        action.text = actionText
        action.textSize = 13f
        action.setTextColor(ThemeStyle.color(this, R.attr.mcAccentDeep))
        action.setBackgroundResource(R.drawable.bg_icon_ripple)
        action.setPadding(dp(12), dp(6), dp(12), dp(6))
        action.setOnClickListener { vm.selectPeer(peer) }
        if (selected) row.setBackgroundColor(ThemeStyle.color(this, R.attr.mcAccentSoft))
        row.addView(avatar)
        row.addView(text)
        row.addView(action)
        row.setOnClickListener { vm.selectPeer(peer) }
        return row
    }

    private fun renderCompanions(s: ShareViewModel.State) {
        val container = binding.companionPickList
        val key = s.companions.joinToString { "${it.id}:${it.name}" } + s.pickedCompanions
        if (container.tag == key) return
        container.tag = key
        container.removeAllViews()
        if (s.companions.isEmpty()) {
            container.addView(hintRow("还没有角色"))
            return
        }
        s.companions.forEach { c ->
            container.addView(
                pickRow(
                    avatarId = c.id,
                    avatarRef = c.avatarUri,
                    title = c.name,
                    subtitle = stageText(c),
                    checked = c.id in s.pickedCompanions,
                ) { vm.toggleCompanion(c.id) },
            )
        }
    }

    private fun renderGroups(s: ShareViewModel.State) {
        val container = binding.groupPickList
        val key = s.groups.joinToString { "${it.id}:${it.title}" } + s.pickedGroups
        if (container.tag == key) return
        container.tag = key
        container.removeAllViews()
        if (s.groups.isEmpty()) {
            container.addView(hintRow("还没有群聊"))
            return
        }
        s.groups.forEach { g ->
            val row = pickRow(
                avatarId = 0,
                avatarRef = null,
                title = g.title,
                subtitle = g.topic.ifBlank { "群聊" },
                checked = g.id in s.pickedGroups,
                customAvatar = { view ->
                    val path = g.avatarPath
                    val bmp = if (path.isNotBlank()) ImageMessages.load(path, 96) else null
                    if (bmp != null) view.setImageBitmap(bmp) else view.setImageResource(R.mipmap.ic_launcher)
                },
            ) { vm.toggleGroup(g.id) }
            container.addView(row)
        }
    }

    @SuppressLint("SetTextI18n")
    private fun pickRow(
        avatarId: Long,
        avatarRef: String?,
        title: String,
        subtitle: String,
        checked: Boolean,
        customAvatar: ((ShapeableImageView) -> Unit)? = null,
        onToggle: () -> Unit,
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            setOnClickListener { onToggle() }
        }
        val avatar = ShapeableImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) }
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            setShapeAppearanceModel(
                com.google.android.material.shape.ShapeAppearanceModel.builder(
                    this@ShareActivity, R.style.ShapeAppearance_Metro_Avatar_Small, 0,
                ).build(),
            )
        }
        if (customAvatar != null) customAvatar(avatar) else AvatarLoader.bind(avatar, avatarId, avatarRef)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        column.addView(TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(getColor(R.color.qq_text))
        })
        column.addView(TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(getColor(R.color.qq_muted))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })

        val box = TextView(this).apply {
            text = if (checked) "✓" else ""
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.qq_blue_dark))
            background = androidx.core.content.ContextCompat.getDrawable(
                this@ShareActivity, R.drawable.bg_tag_pill,
            )
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            compoundDrawablePadding = 0
        }
        if (!checked) box.alpha = 0.4f
        row.addView(avatar)
        row.addView(column)
        row.addView(box)
        return row
    }

    private fun hintRow(label: String): View = TextView(this).apply {
        text = label
        textSize = 12f
        setTextColor(getColor(R.color.qq_muted))
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun stageText(c: CompanionEntity): String =
        listOf(c.relationshipStage).plus(personalityStyle(c)).filter { it.isNotBlank() }.joinToString(" · ")

    private fun personalityStyle(c: CompanionEntity): String = runCatching {
        val p = com.rabbitc.aicompanion.core.prompt.PromptAssembler.parsePersonality(c.personalityJson)
        (p.styles + p.emotions).take(2).joinToString("、")
    }.getOrDefault("")

    // ---------------------------------------------------------------- 发送

    private fun confirmAndSend() {
        val s = lastRendered ?: return
        val target = s.target ?: return
        val count = s.pickedCompanions.size + s.pickedGroups.size
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("发送给 ${target.displayName}？")
            .setMessage(
                "将发送 $count 项内容到 ${target.address}:${target.port}\n\n" +
                    "会发送：角色名称、人格设定、头像；群聊设定（话题 / 世界观 / 成员与立场）。\n\n" +
                    "不会发送：聊天记录；API Key 与 AI 服务配置。\n\n" +
                    "对方收到后会新建这些角色和群聊，不会覆盖对方已有的数据。",
            )
            .setPositiveButton("发送") { _, _ -> vm.send() }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        fun intent(context: Context): Intent = Intent(context, ShareActivity::class.java)
    }
}
