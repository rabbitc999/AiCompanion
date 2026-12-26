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
import com.rabbitc.aicompanion.CompanionApp
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.ai.LowBalanceWatcher
import com.rabbitc.aicompanion.core.chat.ChatDrafts
import com.rabbitc.aicompanion.core.companion.SampleCompanions
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.update.UpdateChecker
import com.rabbitc.aicompanion.databinding.ActivityConversationsBinding
import com.rabbitc.aicompanion.databinding.PopupAddMenuBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.companion.CompanionDuplicateActivity
import com.rabbitc.aicompanion.ui.companion.CompanionEditActivity
import com.rabbitc.aicompanion.ui.favorites.FavoritesActivity
import com.rabbitc.aicompanion.ui.settings.SettingsActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 消息页（首页，也是启动页）：像 QQ 消息列表那样，一屏看到一个角色 + 最近一条消息 + 时间。
 * 侧滑可置顶 / 隐藏会话；隐藏的会话收进底部聚合入口。
 *
 * 原来是一个 Fragment（挂在导航图的空壳 Activity 里）。改成独立 Activity 的原因：
 * 首页是一个**根**，不是某个页面的下级——它有自己的标题栏、自己的返回语义（返回=退出应用），
 * 挂在导航图里会跟「设置 / 记忆」这些真正的二级页共用一套返回栈，越用越绕。
 *
 * 数据中心也各自是 Activity（带着角色 id 打开），全应用不再有导航图。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityConversationsBinding

    private val vm: ConversationsViewModel by viewModels { ConversationsViewModel.factory(this) }

    /** 选角色 JSON 后进复制页（导入模式）确认名字 / 关系 / 是否带记忆。 */
    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) startActivity(CompanionDuplicateActivity.intentImport(this, uri))
    }

    private val adapter = ConversationListAdapter(
        onOpenSingle = { row -> openSingle(row) },
        onOpenHidden = { row -> showHidden(row) },
        onPin = {
            if (it is ConversationRow.Hidden) vm.setHidden(it, false) else vm.togglePin(it)
        },
        onHide = {
            // 隐藏/取消隐藏都不再二次确认，和侧滑操作一样即点即生效
            vm.setHidden(it, it !is ConversationRow.Hidden)
        },
    )

    private var allRows: List<ConversationRow> = emptyList()
    private var query: String = ""

    /** 草稿读取的代次：行数据变了会重读，旧结果回来时别覆盖新的。 */
    private var draftsGen = 0

    /** 已经弹过的低余额批次（按 seq），避免切页面回来重复打扰。 */
    private var lastLowBalanceSeq = 0L

    /** 新消息通知：首次进首页时申请一次，之后由用户在系统设置里管。 */
    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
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
        binding.btnFavorites.setOnClickListener {
            startActivity(Intent(this, FavoritesActivity::class.java))
        }
        binding.btnAddSamples.setOnClickListener { confirmAddSamples() }
        // 底部只留信息 / 联系人 / 设置三个根页面，平级切换、无动画
        com.rabbitc.aicompanion.ui.BottomNav.bind(
            this, binding.bottomNav.root, com.rabbitc.aicompanion.ui.BottomNav.Tab.MESSAGES,
        )
        binding.searchInput.doAfterTextChanged {
            query = it?.toString()?.trim().orEmpty()
            render()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.rows.collect { rows ->
                    // null = 首帧 DB 查询还没回来。别 render()：否则会先画一帧空态，
                    // 再等草稿读取 / 布局走完才看到列表，看起来像卡了 3 秒。
                    if (rows == null) return@collect
                    allRows = rows
                    render()
                    refreshDrafts()
                    // 人物列表首屏渲染完成后才查余额：fetchBalance 是同步阻塞网络调用
                    // （readTimeout 最高 60s），放在 App.onCreate 会和首屏加载抢 IO 线程池，
                    // 让人物列表显示变慢。post 到下一帧确保列表已完成一次布局；App 侧幂等，
                    // 切页面回来重复到这也不会再查一次。
                    binding.list.post {
                        (application as CompanionApp).ensureLowBalanceScan()
                    }
                }
            }
        }

        // 每个应用进程只静默查一次更新。必须传 Activity：弹窗拿 Application 上下文没有 token，
        // 之前挂在 Application.onCreate 时查到了也弹不出来。底部导航切回信息页会重建本页，
        // checkOnLaunch 的进程级标记会挡住重复检查；系统杀掉进程后重新打开才会再查，
        // 且用户点过「跳过此版本」或关了开关时同样早退。
        UpdateChecker.checkOnLaunch(this)

        // 冷启动扫到的低余额服务：以 Activity 上下文弹窗（Application 没有 token）。
        // 检测在后台跑，弹窗时结果可能还没到，所以订阅 StateFlow；seq 保证每批只弹一次。
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                (application as CompanionApp).lowBalance.collect { notice ->
                    if (notice.services.isEmpty() || notice.seq <= lastLowBalanceSeq) return@collect
                    lastLowBalanceSeq = notice.seq
                    showLowBalanceTip(notice.services)
                }
            }
        }
    }

    /**
     * 余额见底的温暖提醒：把「谁的口粮快没了 + 可能回不动 + 记得投喂」说清楚。
     * 只做一个「知道啦」按钮，不引导跳页——充值入口在 AI 服务页本来就有。
     */
    private fun showLowBalanceTip(services: List<LowBalanceWatcher.LowService>) {
        val title = "给 Ta 们投喂一下吧～"
        val body = services.joinToString("\n\n") { it.message }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle(title)
            .setMessage(body)
            .setPositiveButton("知道啦", null)
            .show()
    }

    /**
     * 页面重新回到前台时刷新数据或状态。
     * 回到前台时数据可能已被其他页面改动，需重新读取。
     */
    override fun onResume() {
        super.onResume()
        // 从聊天页回来时草稿可能新增 / 清空了，只需重读草稿。
        // 行数据由 rows 的 collect 负责，这里不再 render()：否则先用旧草稿画一遍、
        // 异步草稿回来再画一遍，返回首页会连刷两次列表掉帧。refreshDrafts 自己会比较，
        // 草稿没变时一次重绑都不发。
        if (::binding.isInitialized) refreshDrafts()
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
        // 和空态里那个按钮走同一段逻辑（同一份确认文案、同一份示例人设）
        content.rowAddSamples.setOnClickListener {
            popup.dismiss()
            confirmAddSamples()
        }
        content.rowImportCompanion.setOnClickListener {
            popup.dismiss()
            importPicker.launch(arrayOf("*/*"))
        }

        // 右对齐按钮：偏移量 = 按钮宽 - 浮层宽（浮层右边缘贴按钮右边缘，三角正好指向按钮中心）
        val xoff = binding.btnAdd.width - widthPx
        popup.showAsDropDown(binding.btnAdd, xoff, (2 * resources.displayMetrics.density).toInt())
    }

    /**
     * 根据当前状态刷新界面。
     * 状态集中渲染，避免多处零散更新导致不一致。
     */
    private fun render() {
        val shown = if (query.isEmpty()) {
            allRows
        } else {
            allRows.filter { row ->
                val name = when (row) {
                    is ConversationRow.Single -> row.row.companionName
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
     * 草稿预览异步加载。
     *
     * `ChatDrafts.all()` 会把整个草稿 SharedPreferences 读进内存——图片附件的 base64 也可能
     * 在其中。放在 render() 里同步做，首屏会被它拖住几秒才看到列表。这里先让列表用
     * 「最后一条消息」正常显示，草稿读回来再局部刷新那几行。
     */
    private fun refreshDrafts() {
        val gen = ++draftsGen
        lifecycleScope.launch(Dispatchers.IO) {
            val drafts = ChatDrafts.all(this@MainActivity)
            withContext(Dispatchers.Main) {
                if (gen != draftsGen || isFinishing || isDestroyed) return@withContext
                // onResume / 搜索每次都会走到这，草稿大多没变。比较后再决定要不要重绑：
                // 草稿没变时跳过，省掉一次可见项全量 invalidate，返回首页不掉帧。
                if (adapter.drafts == drafts) return@withContext
                adapter.drafts = drafts
                // 草稿变了但行数据没变时 DiffUtil 不会重绑，手动刷一下可见项
                adapter.notifyItemRangeChanged(0, adapter.itemCount)
            }
        }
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

    /**
     * 打开Single。
     *
     * @param row row
     */
    private fun openSingle(row: com.rabbitc.aicompanion.core.data.db.ChatListRow) {
        // 未读在聊天页 onResume 里清零，这里不再单独做一次（多一次写库也没意义）
        startActivity(ChatActivity.intent(this, row.companionId))
    }

    /**
     * 点底部的「隐藏会话」：进独立聚合页，一屏看全被收起的会话。
     * 原来这里是居中 Dialog 列一串名字，会话一多就挤成小字；列表页自身负责恢复 / 全部恢复。
     */
    private fun showHidden(@Suppress("UNUSED_PARAMETER") row: ConversationRow.Hidden) {
        startActivity(HiddenConversationsActivity.intent(this))
    }

    /**
     * 页面或视图销毁时释放资源、解绑监听。
     * 防止监听器持有引用造成泄漏。
     */
    override fun onDestroy() {
        super.onDestroy()
        binding.list.adapter = null
    }
}
