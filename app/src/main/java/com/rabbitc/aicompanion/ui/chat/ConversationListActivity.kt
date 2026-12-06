package com.rabbitc.aicompanion.ui.chat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.widget.PopupWindow
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.companion.SampleCompanions
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.update.UpdateChecker
import com.rabbitc.aicompanion.databinding.ActivityConversationsBinding
import com.rabbitc.aicompanion.databinding.PopupAddMenuBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.companion.CompanionEditActivity
import com.rabbitc.aicompanion.ui.group.GroupEditActivity
import com.rabbitc.aicompanion.ui.provider.ProvidersActivity
import com.rabbitc.aicompanion.ui.settings.SettingsActivity
import com.rabbitc.aicompanion.ui.settings.ThemeStyleActivity
import kotlinx.coroutines.launch

/**
 * 消息页（首页，也是启动页）：像 QQ 消息列表那样，一屏看到一个角色 / 一个群 + 最近一条消息 + 时间。
 * 侧滑可置顶 / 隐藏会话；隐藏的会话收进底部聚合入口。
 *
 * 原来是一个 Fragment（挂在一个空壳 MainActivity 的导航图里）。改成独立 Activity 的原因：
 * 首页是一个**根**，不是某个页面的下级——它有自己的标题栏、自己的返回语义（返回=退出应用），
 * 挂在导航图里会跟「设置 / 记忆」这些真正的二级页共用一套返回栈，越用越绕。
 *
 * 长期记忆 / 记忆画像 / 数据中心也各自是 Activity（带着角色 id 打开），全应用不再有导航图。
 */
class ConversationListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityConversationsBinding

    private val vm: ConversationsViewModel by viewModels { ConversationsViewModel.factory(this) }

    private val adapter = ConversationListAdapter(
        onOpenSingle = { row -> openSingle(row) },
        onOpenGroup = { row -> openGroup(row) },
        onOpenHidden = { row -> showHidden(row) },
        onPin = {
            if (it is ConversationRow.Hidden) vm.setHidden(it, false) else vm.togglePin(it)
        },
        onHide = {
            if (it is ConversationRow.Hidden) vm.setHidden(it, false) else confirmHide(it)
        },
    )

    private var allRows: List<ConversationRow> = emptyList()
    private var query: String = ""

    /** 新消息通知：首次进首页时申请一次，之后由用户在系统设置里管。 */
    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        binding = ActivityConversationsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 导航栏区域用 root 底色填充，列表内容在上方
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        MetroInsets.padHead(binding.headBar)

        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        binding.list.itemAnimator = null

        binding.btnAdd.setOnClickListener { showAddMenu() }
        binding.btnAddSamples.setOnClickListener { confirmAddSamples() }
        // 设置是首页的二级页
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        // 配色是一眼就能定的外观偏好，从首页直接进（不放进设置页再跳一层）
        binding.btnPalette.setOnClickListener {
            startActivity(Intent(this, ThemeStyleActivity::class.java))
        }
        // AI 服务同理：它决定角色会不会说话，是新用户第一件要配的事，从首页直达
        binding.btnAi.setOnClickListener {
            startActivity(Intent(this, ProvidersActivity::class.java))
        }
        binding.searchInput.doAfterTextChanged {
            query = it?.toString()?.trim().orEmpty()
            render()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.rows.collect {
                    allRows = it
                    render()
                }
            }
        }

        // 开机后在主界面静默查一次更新。必须传 Activity：弹窗拿 Application 上下文没有 token，
        // 之前挂在 Application.onCreate 时查到了也弹不出来。限频和同版本只提示一次都在
        // checkOnLaunch 内部，onCreate 调一次不会重复打扰。
        UpdateChecker.checkOnLaunch(this)
    }

    /**
     * 右上角「＋」：气泡菜单（QQ 那种从按钮下方弹的浮层），不是弹框。
     *
     * 位置：浮层右边缘对齐按钮右边缘，顶部小三角对准按钮中心。三角是按
     * 「卡片 200dp + 距右 14dp + 三角宽 16dp」算好的，改宽度要同步改这里的偏移。
     */
    private fun showAddMenu() {
        val content = PopupAddMenuBinding.inflate(layoutInflater)
        // 宽度必须给死：PopupWindow 用 WRAP_CONTENT 时，卡片里 match_parent 的行会塌成一条
        val widthPx = resources.getDimensionPixelSize(R.dimen.popup_menu_width)
        val popup = PopupWindow(
            content.root,
            widthPx,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true,
        ).apply {
            // 圆角和阴影都由内容自己画；窗口背景必须透明，否则会出现一个直角灰底
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = 8 * resources.displayMetrics.density
            isOutsideTouchable = true
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        }

        content.rowNewCompanion.setOnClickListener {
            popup.dismiss()
            startActivity(CompanionEditActivity.intent(this, 0L))
        }
        content.rowNewGroup.setOnClickListener {
            popup.dismiss()
            startActivity(GroupEditActivity.intentCreate(this))
        }
        // 和空态里那个按钮走同一段逻辑（同一份确认文案、同一份示例人设）
        content.rowAddSamples.setOnClickListener {
            popup.dismiss()
            confirmAddSamples()
        }

        // 右对齐按钮：偏移量 = 按钮宽 - 浮层宽（浮层右边缘贴按钮右边缘，三角正好指向按钮中心）
        val xoff = binding.btnAdd.width - widthPx
        popup.showAsDropDown(binding.btnAdd, xoff, (2 * resources.displayMetrics.density).toInt())
    }

    private fun render() {
        val shown = if (query.isEmpty()) {
            allRows
        } else {
            allRows.filter { row ->
                val name = when (row) {
                    is ConversationRow.Single -> row.row.companionName
                    is ConversationRow.Group -> row.row.title
                    is ConversationRow.Hidden -> "隐藏会话"
                }
                name.contains(query, ignoreCase = true)
            }
        }
        adapter.submitList(shown)
        val empty = shown.isEmpty()
        binding.emptyBox.isVisible = empty
        binding.emptyHint.text = if (allRows.isEmpty()) {
            "还没有角色。点右上角「＋」自己创建一个，或者先加几个示例角色试试。"
        } else {
            "没有找到「$query」"
        }
        // 只有「一个角色都没有」才给示例入口；搜索没结果时不该冒出来（那是在找人，不是要建人）
        binding.btnAddSamples.isVisible = allRows.isEmpty()
        binding.emptySub.isVisible = allRows.isEmpty()
        applySearchStyle(hasPinned = allRows.any { it.pinned })
    }

    /**
     * 搜索条配色随「有没有置顶会话」切换。
     *
     * 置顶行自带浅灰底，搜索条这时也用「灰条 + 白框」才接得上；
     * 没有置顶时整页是白列表，一条灰带横在顶上很突兀，于是反过来：
     * 外层白、输入框浅灰。
     */
    private fun applySearchStyle(hasPinned: Boolean) {
        binding.searchBar.setBackgroundColor(
            ContextCompat.getColor(this, if (hasPinned) R.color.qq_field else R.color.qq_card),
        )
        binding.searchBox.setBackgroundResource(
            if (hasPinned) R.drawable.bg_search_white else R.drawable.bg_search_field,
        )
    }

    /**
     * 添加系统自带的示例角色。
     *
     * 这一步原来在「角色」页里，页面删掉后挪到空态上：新用户面对空白列表时，
     * 「不用自己想人设、加完立刻能聊」比「自己填一张长表单」更容易开始。
     */
    private fun confirmAddSamples() {
        val names = SampleCompanions.all.joinToString("、") { it.name }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("添加示例角色？")
            .setMessage(
                "会添加 ${SampleCompanions.all.size} 个风格不一样的角色：\n\n$names\n\n" +
                    "每个人设之后都能改。重名会自动加序号，不会覆盖你已有的角色。",
            )
            .setPositiveButton("添加") { _, _ ->
                vm.addSamples { created ->
                    Toast.makeText(this, "已添加 ${created.size} 个角色", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun openSingle(row: com.rabbitc.aicompanion.core.data.db.ChatListRow) {
        // 未读在聊天页 onResume 里清零，这里不再单独做一次（多一次写库也没意义）
        startActivity(ChatActivity.intent(this, row.companionId))
    }

    private fun openGroup(row: com.rabbitc.aicompanion.core.data.db.GroupListRow) {
        startActivity(ChatActivity.intentGroup(this, row.conversationId))
    }

    private fun confirmHide(row: ConversationRow) {
        val name = when (row) {
            is ConversationRow.Single -> row.row.companionName
            is ConversationRow.Group -> row.row.title
            is ConversationRow.Hidden -> return
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("隐藏与「$name」的会话？")
            .setMessage("会话会收到底部「隐藏会话」，角色 / 群和聊天记录都保留；有新消息时仍会提示你。")
            .setPositiveButton("隐藏会话") { _, _ -> vm.setHidden(row, true) }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 点底部的「隐藏会话」：列出被收起的会话，点一条就恢复并打开。 */
    private fun showHidden(row: ConversationRow.Hidden) {
        val labels = row.sessions.map { session ->
            val name = when (session) {
                is ConversationRow.Single -> session.row.companionName
                is ConversationRow.Group -> session.row.title
                is ConversationRow.Hidden -> "隐藏会话"
            }
            if (session.unreadCount > 0) "$name（${session.unreadCount} 条新消息）" else name
        }.toTypedArray()
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("隐藏会话")
            .setItems(labels) { _, which ->
                val session = row.sessions[which]
                vm.setHidden(session, false)
                when (session) {
                    is ConversationRow.Single -> openSingle(session.row)
                    is ConversationRow.Group -> openGroup(session.row)
                    is ConversationRow.Hidden -> Unit
                }
            }
            .setNeutralButton("全部恢复") { _, _ -> vm.setHidden(row, false) }
            .setNegativeButton("取消", null)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        binding.list.adapter = null
    }
}
