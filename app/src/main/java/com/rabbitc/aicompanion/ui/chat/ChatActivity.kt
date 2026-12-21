package com.rabbitc.aicompanion.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import android.widget.Toast
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.core.chat.ChatDrafts
import com.rabbitc.aicompanion.core.chat.ChatDisplayPolicy
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.FavoriteEntity
import com.rabbitc.aicompanion.core.data.db.QuoteSnapshot
import com.rabbitc.aicompanion.core.forward.ForwardItem
import com.rabbitc.aicompanion.core.forward.ForwardSnapshot
import com.rabbitc.aicompanion.core.favorite.FavoriteSend
import com.rabbitc.aicompanion.ui.favorites.FavoriteSendActivity
import com.rabbitc.aicompanion.ui.plugin.PluginDetailActivity
import com.rabbitc.aicompanion.core.user.UserPrefs
import com.rabbitc.aicompanion.core.location.LocationRepository
import com.rabbitc.aicompanion.core.permission.SystemPermissionRequester
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.voice.SpeechBaseline
import com.rabbitc.aicompanion.core.voice.SpeechOutput
import com.rabbitc.aicompanion.core.voice.SpeechText
import com.rabbitc.aicompanion.core.voice.SystemSpeechOutput
import com.rabbitc.aicompanion.core.voice.VoiceSettings
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.databinding.ActivityChatBinding
import com.rabbitc.aicompanion.databinding.ItemPendingFileBinding
import com.rabbitc.aicompanion.databinding.ItemPendingImageBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 单聊页（独立 Activity，参考 QQ 单聊）。
 *
 * 布局见 `res/layout/activity_chat.xml`：标题栏（头像 / 名字 / 关系阶段 / 聊天设置入口）
 * + 消息区（背景可切换）+ 输入区（输入框 / 发送 / 停止 / 底部工具条）。
 *
 * 背景、置顶、导出、删记录这些「设置」类操作都收在 [ChatSettingsActivity] 里，
 * 标题栏只留一个「≡」入口，不再按功能往右排图标。
 */
class ChatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatBinding
    private lateinit var db: AppDatabase

    /** 普通聊天回复的朗读器；只有单聊、且标题栏声音图标打开时才用。 */
    private var chatSpeech: SpeechOutput? = null
    /** 播报基线：进聊天页不补读历史，打开播报也不补读，只读之后新到的回复（判定见 [SpeechBaseline]）。 */
    private val speechBaseline = SpeechBaseline()

    /** 连发的多条气泡先攒着，最后一条落库后合并成一次播报。 */
    private val pendingSpeech = mutableListOf<String>()
    private var speechFlushJob: Job? = null

    private val companionId: Long by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }

    /**
     * ViewModel 挂在应用上：退出聊天页 / 切到首页 / 按 Home 都不会取消正在接收的回复。
     * 具体说明见 [com.rabbitc.aicompanion.CompanionApp.chatViewModelStoreOwner]。
     */
    private val appVmOwner: androidx.lifecycle.ViewModelStoreOwner
        get() = (application as com.rabbitc.aicompanion.CompanionApp).chatViewModelStoreOwner

    /** 草稿按角色存，切角色后还能回来接着写。 */
    private val draftKey: String get() = ChatDrafts.singleKey(companionId)

    private val vm: ChatViewModel by lazy {
        ViewModelProvider(
            appVmOwner,
            ChatViewModel.factory(this, companionId),
        )["single_$companionId", ChatViewModel::class.java]
    }

    private val adapter = MessageAdapter(
        onLongPress = { msg, anchor -> showMessageActions(msg, anchor) },
        onOpenImage = { path -> ImagePreviewDialog.show(this, path) },
        onOpenFile = { path -> showFileHint(path) },
        onOpenBlock = { block -> openBlock(block) },
        onQuoteClick = { msg -> jumpToQuote(msg) },
        onOpenForward = { content -> openForwardDetail(content) },
    ).apply { onToggleSelect = { msg -> toggleSelect(msg) } }

    private var messages: List<MessageEntity> = emptyList()
    private var generation = ChatViewModel.GenerationState()
    private var active: CompanionEntity? = null

    /**
     * 输入框原始背景与活跃期（生成 / 出错 / 庆祝）才挂上的彩虹跑马灯边框。
     * 只替换 background，不加覆盖层，免得改变布局层级后再次打断输入框的触摸 / 键盘逻辑。
     */
    private lateinit var normalInputBackground: Drawable
    private var rainbowBorder: RainbowBorderDrawable? = null
    /** 上一帧是否在生成：用来识别「一轮刚完成」，好播一次庆祝闪光。 */
    private var wasGenerating = false

    /** 单聊标题栏是否显示关系类型；关系页的开关控制，进页面/onResume 时读一次。 */
    private var showRelationKind: Boolean = ChatDisplayPolicy.DEFAULT_SHOW_RELATION_KIND

    /** 待发送的引用：点「引用」时记下，发送成功 / 点关闭时清掉。 */
    private var pendingQuote: QuoteSnapshot? = null

    /** 多选模式：输入区换成操作栏，点消息勾选，底部批量复制 / 删除。 */
    private var selectMode = false
    private val selectedIds = linkedSetOf<Long>()


    /** 角色是否已经读到过一次：用来区分「还没加载」和「真的被删了」。 */
    private var companionLoaded = false
    private var companions: List<CompanionEntity> = emptyList()

    /** 相册选择器：支持一次选多张，进待发附件栏。 */
    private val photoPicker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        uris.forEach { vm.addImageAttachment(this, it) }
    }

    /**
     * 相机拍照：调用系统相机，把照片写进应用私有目录，再走和相册一样的图片链路。
     *
     * 用 TakePicture + FileProvider 而不是自己写相机预览：权限归系统相机 App，
     * 我们既不申请 CAMERA 权限也不碰相机硬件，只提供一块私有文件让它写入。
     * 拍照取消（success=false）时把空文件删掉，不留在目录里占空间。
     */
    private var pendingCameraUri: Uri? = null
    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (!success || uri == null) {
            runCatching { uri?.let { contentResolver.delete(it, null, null) } }
            return@registerForActivityResult
        }
        vm.addImageAttachment(this, uri)
    }

    /** 选文件（文档）发给角色。 */
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        vm.addFileAttachment(this, uri)
    }

    /** 插件执行需要系统权限（如定位）时由这里弹出系统授权框。 */
    private val pluginPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            SystemPermissionRequester.onPermissionResult(lastRequestedPermission, granted)
        }
    private var lastRequestedPermission: String = android.Manifest.permission.ACCESS_FINE_LOCATION

    /**
     * 「发送收藏」：挑一条收藏发进当前会话。
     *
     * 选择页只回传收藏 id，正文在聊天页现查现取——收藏快照可能被删，
     * 拿到 id 再查能顺带发现「这条收藏已经不在了」。
     */
    private val favoritePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != android.app.Activity.RESULT_OK) return@registerForActivityResult
            val id = result.data?.getLongExtra(FavoriteSendActivity.EXTRA_FAVORITE_ID, 0L) ?: 0L
            if (id > 0) sendFavorite(id)
        }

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
        SystemPermissionRequester.register { permission ->
            lastRequestedPermission = permission
            pluginPermissionLauncher.launch(permission)
        }

        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        normalInputBackground = binding.inputBox.background
        db = AppDatabase.get(this)

        MetroInsets.padHead(binding.headBar)
        // 副标题显示关系类型，点一下进关系页看好感度曲线。
        binding.subtitle.setOnClickListener {
            val id = companionId
            if (id > 0) {
                startActivity(com.rabbitc.aicompanion.ui.relation.RelationActivity.intent(this, id))
            }
        }
        // 底部同时避让导航栏与输入法：键盘弹起时输入框贴在键盘上
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, maxOf(bars.bottom, ime))
            // 输入法弹起说明用户要打字：收起「更多」面板，别让键盘和面板叠在一起。
            // 这里只看「可见」事件：展开面板时主动收键盘只会产生 IME 不可见事件，不会自触发。
            // 不用标志位屏蔽：键盘本来就没弹出时点加号会拿不到复位事件，导致以后再也不收面板。
            if (imeVisible || ime > 0) closeMorePanel()
            insets
        }

        binding.messageList.layoutManager = LinearLayoutManager(this)
        binding.messageList.adapter = adapter
        setupLoadOlder()

        binding.btnBack.setOnClickListener {
            if (binding.morePanel.isVisible) closeMorePanel()
            else if (selectMode) exitSelectMode() else goBack()
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            /**
             * 处理系统返回键。
             * 在返回前先退出多选/输入等中间态，避免直接退出页面。
             */
            override fun handleOnBackPressed() {
                // 展开的「更多」面板先收起；再多选时系统返回先退出多选，不要直接离开聊天页
                if (binding.morePanel.isVisible) closeMorePanel()
                else if (selectMode) exitSelectMode() else goBack()
            }
        })
        binding.btnSend.setOnClickListener {
            closeMorePanel()
            val rawText = binding.inputBox.text.toString()
            // 插件拦截在后台线程执行：Slash 命令 / 发送前改写都在这里完成。
            // 拦截失败时 process 返回原文，聊天主流程不受影响。
            lifecycleScope.launch {
                val effective = PluginSendGate.process(this@ChatActivity, rawText)
                if (effective == null) {
                    // 命令被插件消费或发送被取消：清输入框，但不落库、不请求模型
                    binding.inputBox.setText("")
                    return@launch
                }
                // 空会话里发第一条：没有历史可以当基线，回过来这条要能读出来
                if (messages.isEmpty()) speechBaseline.startFresh()
                vm.send(effective, pendingQuote)
                clearQuote()
                binding.inputBox.setText("")
            }
        }
        binding.btnStop.setOnClickListener { vm.stop() }
        binding.btnErrorClose.setOnClickListener { vm.clearError() }
        binding.btnRetry.setOnClickListener { vm.retryLast() }
        binding.btnEmoji.setOnClickListener { showEmojiPicker() }
        binding.btnMore.setOnClickListener { toggleMorePanel() }
        // 点输入框要打字：收起「更多」面板，并显式把键盘拉起来。
        // 不能在 ACTION_DOWN 阶段收面板——那会改变布局、打断这次触摸的点击序列，
        // 结果面板收了但键盘弹不出来；收面板放到点击完成后，再主动 showSoftInput。
        binding.inputBox.setOnClickListener {
            closeMorePanel()
            binding.inputBox.requestFocus()
            getSystemService(InputMethodManager::class.java)
                ?.showSoftInput(binding.inputBox, 0)
        }
        // 聚焦时彩虹边框增亮增饱和，失焦缓退（与参考插件一致）
        binding.inputBox.setOnFocusChangeListener { _, focused ->
            rainbowBorder?.setFocused(focused)
        }
        setupMorePanel()
        binding.btnCancelQuote.setOnClickListener { clearQuote() }
        binding.btnExitSelect.setOnClickListener { exitSelectMode() }
        binding.btnSelectAll.setOnClickListener { selectAllMessages() }
        binding.btnCopySelected.setOnClickListener { copySelectedMessages() }
        binding.btnForwardSelected.setOnClickListener {
            startForward(messages.filter { it.id in selectedIds }.map { it.id }.reversed())
        }
        binding.btnDeleteSelected.setOnClickListener { confirmDeleteSelected() }
        // 聊天记忆 / 心情 / 关系已经挪进聊天设置页的「关于 Ta」卡片，输入区只留说话相关的按钮
        // 点头像也能进关系页（保留这个快捷入口：想看看好感度时不用绕一圈设置）
        binding.btnChatSettings.setOnClickListener { openChatSettings() }
        binding.btnVoice.setOnClickListener {
            val enabled = !VoiceSettings.isTtsEnabled(this)
            VoiceSettings.setTtsEnabled(this, enabled)
            renderVoiceIcon()
            if (!enabled) {
                cancelPendingSpeech()
                chatSpeech?.stop()
                Toast.makeText(this, "已关闭语音播报", Toast.LENGTH_SHORT).show()
            } else {
                // 打开只负责打开开关：已有消息一律不补读，之后新到的回复才朗读（判定见 SpeechBaseline）。
                // 这样关掉再打开也不会把刚取消的那条重播一遍。
                Toast.makeText(this, "已开启语音播报", Toast.LENGTH_SHORT).show()
            }
        }
        binding.inputBox.doAfterTextChanged { text ->
            // 输入即存草稿：退出聊天页或切会话后还能回来接着写。
            ChatDrafts.saveText(this@ChatActivity, draftKey, text?.toString().orEmpty())
            // 相关性排序跟着输入走，附加 Token 的预览也要实时重算
            vm.onComposing(text?.toString().orEmpty())
            updateSendState()
        }

        // 语音播报默认关闭，点一下才开启
        binding.btnVoice.isVisible = true
        renderVoiceIcon()
        observe()
        loadBackground()
        restoreDraft()
    }

    /** 把当前待发附件写进草稿。 */
    private fun saveDraftAttachments() {
        ChatDrafts.saveItems(this, draftKey, vm.pendingAttachments.value.map {
            ChatDrafts.DraftAttachment(
                id = it.attachmentId,
                path = it.localPath,
                dataUrls = it.dataUrls,
                name = it.doc?.name.orEmpty(),
                kind = it.doc?.kind?.name.orEmpty(),
                pages = it.doc?.pages ?: 0,
                remoteFileId = it.doc?.remoteFileId.orEmpty(),
                text = it.doc?.text.orEmpty(),
            )
        })
    }

    /** 进聊天页先回填上次的未发送内容：草稿只存本机，发送后自动清掉。 */
    private fun restoreDraft() {
        val draft = ChatDrafts.load(this, draftKey)
        if (draft.text.isNotBlank()) {
            binding.inputBox.setText(draft.text)
            binding.inputBox.setSelection(draft.text.length)
        }
        if (draft.items.isNotEmpty()) {
            vm.restorePendingAttachments(draft.items)
        }
    }

    /**
     * 页面重新回到前台时刷新数据或状态。
     * 回到前台时数据可能已被其他页面改动，需重新读取。
     */
    override fun onResume() {
        super.onResume()
        ConversationPresence.enterSingle(companionId)

        lifecycleScope.launch(Dispatchers.IO) {
            db.companionDao().clearUnread(companionId)
        }
        // 沉默有 3–15 分钟上限：回到聊天页时重算一次，已读状态才会按时消失
        lifecycleScope.launch { vm.refreshMood() }
        // 设置页可能刚改过记忆 / 画像 / 摘要开关，回来立刻重算附加 Token 预览
        vm.refreshAttachedTokens()
        // 聊天摘要：关着 app 期间如果攒够了轮数，回聊天页时补一次
        vm.maybeRollSummary()
        // 从聊天背景页选完回来，这里重读一次才生效（背景存在 app_settings 里）
        loadBackground()
        // 关系页改完「隐藏关系/心情变化」回来要立刻生效：读设置后由 setter 全量重绑历史气泡
        lifecycleScope.launch {
            // 四项偏好一次读完：原来三次 withContext(IO) 要做三次主↔IO 往返，
            // 每次往返都会推迟下面的 setter / renderHeader。这里合并成一次 IO 连续查完，
            // 再按整理好的顺序回到主线程依次赋值——读取无依赖，顺序不变、结果不变。
            /**
             * Prefs 类。
             */
            data class Prefs(
                val hideAffinity: Boolean,
                val hideMood: Boolean,
                val showRelation: Boolean,
                val strip: Boolean,
            )
            val p = withContext(Dispatchers.IO) {
                val dao = db.appSettingsDao()
                Prefs(
                    hideAffinity = dao.getBool(
                        ChatDisplayPolicy.KEY_HIDE_AFFINITY_HINTS,
                        ChatDisplayPolicy.DEFAULT_HIDE_AFFINITY_HINTS,
                    ),
                    hideMood = dao.getBool(
                        ChatDisplayPolicy.KEY_HIDE_MOOD_HINTS,
                        ChatDisplayPolicy.DEFAULT_HIDE_MOOD_HINTS,
                    ),
                    showRelation = dao.getBool(
                        ChatDisplayPolicy.KEY_SHOW_RELATION_KIND,
                        ChatDisplayPolicy.DEFAULT_SHOW_RELATION_KIND,
                    ),
                    strip = dao.getBool(
                        ChatDisplayPolicy.KEY_STRIP_TRAILING_PUNCTUATION,
                        ChatDisplayPolicy.DEFAULT_STRIP_TRAILING_PUNCTUATION,
                    ),
                )
            }
            adapter.applyDisplayPrefs(p.hideAffinity, p.hideMood, p.strip)
            showRelationKind = p.showRelation
            // 标题栏最后渲染，避免前面 setter 的重绑打断标题栏样式（用户定稿顺序）
            renderHeader()
        }
        // 位置只在「活跃时刻」采集 GPS，受 2 小时节流；坐标→城市/区县的反查与天气
        // 已迁到 location-weather 插件：插件 on_timer 按位移/TTL 拉天气，on_prompt 只读缓存。
        // 刚打开开关时的即时定位由插件页带 force 完成。
        if (LocationRepository.isEnabled(this)) {
            lifecycleScope.launch {
                LocationRepository.refresh(this@ChatActivity)
            }
        }
    }

    /**
     * 页面失去焦点时暂停进行中的工作。
     * 避免页面不可见后仍占用资源。
     */
    override fun onPause() {
        // 只要切出去就落一次草稿：输入中 / 选了图还没发，回来要能接着写。
        // doAfterTextChanged 已经实时存文字，这里兜底再存一次 + 补上附件。
        ChatDrafts.saveText(this, draftKey, binding.inputBox.text.toString())
        saveDraftAttachments()
        chatSpeech?.stop()
        ConversationPresence.clear()
        super.onPause()
    }

    /** 标题栏「≡」进聊天设置页：背景 / 置顶 / 导出 / 删记录都收在那里。 */
    private fun openChatSettings() {
        startActivity(ChatSettingsActivity.intentSingle(this, companionId))
    }

    /**
     * 组装「更多」面板的分页网格。
     *
     * 固定入口只有「收藏 / 查找记录」两个高频动作（收藏夹已移出加号面板，走设置页）。
     * 插件走声明式 opt-in：manifest 里写 `ui: [{point:"chat_more", label, icon}]` 才出现，
     * 且必须处于启用状态（设置页开关打开）——没开过的插件（如棋类）不会占面板。
     * 纯后台/自动调用的插件不声明就不会占面板。图标名解析不到时回退到通用插件图标。
     * 横排 + PagerSnapHelper 实现整页吸附，不显示页码指示器（QQ 式滑动翻页）。
     */
    private fun setupMorePanel() {
        val entries = mutableListOf<MoreEntry>()
        // 图片 / 拍照 / 文件三个发送动作从底部工具条挪进来；表情仍留在工具条上。
        entries += MoreEntry(
            "图片",
            drawable = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_image),
        ) {
            closeMorePanel()
            sendOrPickImage()
        }
        entries += MoreEntry(
            "拍照",
            drawable = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_camera),
        ) {
            closeMorePanel()
            takePhoto()
        }
        entries += MoreEntry(
            "文件",
            drawable = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_file),
        ) {
            closeMorePanel()
            pickFile()
        }
        entries += MoreEntry(
            "收藏",
            drawable = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_folder_heart),
        ) {
            closeMorePanel()
            favoritePicker.launch(FavoriteSendActivity.intent(this))
        }
        entries += MoreEntry(
            "查找记录",
            drawable = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_search),
        ) {
            closeMorePanel()
            openHistorySearch()
        }

        val manager = (application as com.rabbitc.aicompanion.CompanionApp).pluginManager
        manager.allManifests().forEach { manifest ->
            // 只有用户在设置页打开了的插件才占面板；关闭的插件（含从没开过的棋类）不显示。
            // 入口本身由 manifest 声明（opt-in），这里再叠加宿主的运行态开关，两者都满足才出现。
            if (!manager.isEnabled(manifest.id)) return@forEach
            val ext = manifest.ui.firstOrNull { it.point == "chat_more" } ?: return@forEach
            val label = ext.label.ifBlank { manifest.name }
            val pluginId = manifest.id
            // 图标来自插件自己的包（SVG），不引用宿主 drawable；读取/渲染失败退回通用机器人图标。
            val iconBitmap = manager.iconSvg(pluginId, ext.icon)
                ?.let { PluginIconSvg.render(it, ICON_PX) }
            entries += MoreEntry(
                label,
                bitmap = iconBitmap,
                drawable = if (iconBitmap == null) {
                    androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_robot)
                } else null,
            ) {
                closeMorePanel()
                openPluginEntry(ext, pluginId)
            }
        }

        binding.morePager.apply {
            layoutManager = LinearLayoutManager(
                this@ChatActivity, LinearLayoutManager.HORIZONTAL, false,
            )
            adapter = MorePanelAdapter(entries)
            isNestedScrollingEnabled = false
        }
        // 每次展开都从第一页开始，避免上次滑到第二页后下次还停在那里。
        PagerSnapHelper().attachToRecyclerView(binding.morePager)
    }

    /**
     * 点聊天更多面板的插件入口：按 manifest 声明的启动参数决定行为。
     *
     * - 带 `launch` 且 `direct=true`：一次性工具，直接 dispatch、把结果作为助手消息上屏（如运势），
     *   不打开任何页面，也不必先做选择；
     * - 带 `launch` 且非 direct：打开插件画布页，按 tool/args 直接进入交互选择页（骰子 / 猜拳 / 棋类）；
     * - 没声明 `launch`：回退到插件详情页（名称 / 权限 / 卸载），兼容老插件。
     */
    private fun openPluginEntry(ext: com.rabbitc.aicompanion.core.plugin.PluginUiExtension, pluginId: String) {
        val launch = ext.launch
        if (launch == null || launch.tool.isBlank()) {
            startActivity(PluginDetailActivity.intent(this, pluginId))
            return
        }
        if (launch.direct) {
            vm.runDirectTool(launch.tool, launch.args) { msg ->
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (companionId <= 0L) {
            Toast.makeText(this, "请先创建一个角色", Toast.LENGTH_SHORT).show()
            return
        }
        val title = launch.title.ifBlank { ext.label.ifBlank { pluginId } }
        startActivity(
            com.rabbitc.aicompanion.ui.plugincanvas.PluginCanvasActivity.intent(
                this, companionId, launch.tool, title, launch.args,
            ),
        )
    }

    /**
     * 工具条「+」展开 / 收起「更多」面板。
     *
     * 展开时先收键盘：否则软键盘会把面板顶没，看起来像点了没反应。
     * 之后输入法再次弹起会自动收面板（见 IME insets 监听），不必再点一次加号。
     * 图标在 + / × 之间切换，和面板状态保持一一对应。
     */
    private fun toggleMorePanel() {
        if (binding.morePanel.isVisible) closeMorePanel() else {
            getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(binding.inputBox.windowToken, 0)
            binding.morePanel.isVisible = true
            binding.morePager.scrollToPosition(0)
            binding.btnMore.setImageResource(R.drawable.ic_close)
            binding.btnMore.contentDescription = "收起更多功能"
        }
    }

    /** 收起「更多」面板并复原加号图标；重复调用无副作用。 */
    private fun closeMorePanel() {
        if (!binding.morePanel.isVisible) return
        binding.morePanel.isVisible = false
        binding.btnMore.setImageResource(R.drawable.ic_add)
        binding.btnMore.contentDescription = "更多功能"
    }

    /**
     * 更多面板「查找记录」：单聊的会话行要现查，拿到 id 才能进查找页。
     * 空会话就不开空白页，和聊天设置里的同名入口保持一种口径。
     */
    private fun openHistorySearch() {
        lifecycleScope.launch {
            val target = withContext(Dispatchers.IO) {
                db.conversationDao().getLatest(companionId)
            }
            if (target == null) {
                Toast.makeText(this@ChatActivity, "这段聊天还没有记录", Toast.LENGTH_SHORT).show()
                return@launch
            }
            startActivity(ChatHistorySearchActivity.intent(this@ChatActivity, target.id, companionId))
        }
    }

    /**
     * 渲染语音图标。
     */
    private fun renderVoiceIcon() {
        val on = VoiceSettings.isTtsEnabled(this)
        binding.btnVoice.setImageResource(if (on) R.drawable.ic_volume_on else R.drawable.ic_volume_off)
        binding.btnVoice.alpha = if (on) 1f else 0.6f
    }

    /**
     * 播报固定走系统合成：不调用服务商语音接口，也不产生语音服务费。
     *
     * 引擎起不来（没设默认引擎 / 没装中文语音包）时弹一次 Toast 说明原因，
     * 否则用户点了声音图标只会得到一片安静。
     */
    private fun ensureChatSpeech(): SpeechOutput {
        chatSpeech?.let { return it }
        val output = SystemSpeechOutput(this) { reason -> showTtsUnavailable(reason) }
        chatSpeech = output
        return output
    }

    /**
     * 系统 TTS 起不来时的兜底。
     *
     * 常见于 `tts_default_synth` 为空（没设默认引擎）或没下载中文语音包：
     * 这时候只说「不可用」没用，得能把人送到系统设置里去选引擎 / 下语音包。
     */
    private fun showTtsUnavailable(reason: String) {
        // 放掉这个起不来的引擎，下次有新回复要念时重新绑定；
        // 否则 failed 会一直粘着，引擎修好了也永远没声。
        chatSpeech?.destroy()
        chatSpeech = null
        if (isFinishing || isDestroyed) return
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("语音播报打不开")
            .setMessage("$reason\n\n可以到系统设置里启用「文字转语音」引擎，并下载中文语音包，再回来试。")
            .setPositiveButton("去设置") { _, _ -> openTtsSettings() }
            .setNegativeButton("知道了", null)
            .show()
    }

    /** TTS 设置页没有公开常量，先试厂商 / 系统那个，失败再退到无障碍设置。 */
    private fun openTtsSettings() {
        val candidates = listOf(
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { startActivity(intent) }.isSuccess) return
        }
        Toast.makeText(this, "这台设备没有找到语音设置页", Toast.LENGTH_SHORT).show()
    }

    /**
     * 连发的多条气泡：先攒着，等最后一条落库后再一次念完。
     *
     * 每条一到就播会被 `QUEUE_FLUSH` 互相打断，听起来只有最后一段。
     * 延迟要大于 ChatViewModel 里 900ms 的气泡间隔；主动消息（没有连发）也会走这里，
     * 只是在下一条来之前安静一小会儿，听感上没差别。
     */
    private fun queueSpeech(contents: List<String>) {
        if (contents.isEmpty()) return
        val cleaned = contents.map(SpeechText::clean).filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return
        pendingSpeech.addAll(cleaned)
        speechFlushJob?.cancel()
        speechFlushJob = lifecycleScope.launch {
            delay(SPEECH_MERGE_DELAY_MS)
            val merged = pendingSpeech.joinToString("\n")
            pendingSpeech.clear()
            if (merged.isNotBlank()) speakReply(merged)
        }
    }

    /** 关播报 / 离开聊天页时丢掉还没念的攒批，别过一会儿突然出声。 */
    private fun cancelPendingSpeech() {
        speechFlushJob?.cancel()
        speechFlushJob = null
        pendingSpeech.clear()
    }

    /**
     * 朗读一段 AI 回复（可能已经是把连发几条拼起来的整段）。
     *
     * 打开播报时不会调用这里；只有 [SpeechBaseline.consumeAll] 判定「这是新到的回复」时才播。
     */
    /**
     * 点聊天里的画布（SVG/HTML 代码块）：带 data-board-game 标记的是可交互棋盘，
     * 进全屏画布页用插件直接走子；其它仍走全屏看图。
     *
     * 用标记而不是猜内容：普通 AI 画图也可能长得像棋盘，只有插件明确声明才接管。
     */
    private fun openBlock(block: RichContent.Block) {
        val game = BOARD_ATTR.find(block.code)?.groupValues?.get(1)
        if (game != null && companionId > 0L) {
            // 棋盘标记即插件 id：具体工具 / 标题 / 开局参数全部由插件自己 manifest 的
            // ui.launch 声明。宿主不认识任何具体棋类，新增棋盘插件无需改这里。
            // 约定：插件棋盘 SVG 写 data-board-game="<自己的 plugin id>"，并在 manifest
            // 声明 ui[].point=chat_more 且带 launch（与聊天「+」面板共用同一份入口配置）。
            val manager = (application as com.rabbitc.aicompanion.CompanionApp).pluginManager
            val ext = manager.allManifests()
                .firstOrNull { it.id == game }
                ?.ui?.firstOrNull { it.point == "chat_more" && it.launch != null }
            if (ext != null) {
                openPluginEntry(ext, game)
                return
            }
        }
        HtmlPreview.showFullScreen(this, block)
    }

    /**
     * 播报回复相关处理。
     *
     * @param text 文本内容
     */
    private fun speakReply(text: String) {
        if (!VoiceSettings.isTtsEnabled(this)) return
        // 正文里可能混着画图的 svg 源码（image 数组会被还原成 ```svg 围栏存进 content），
        // 直接念会把 <path d="..."> 一个字符一个字符读出来，所以先洗成纯文字。
        val plain = SpeechText.clean(text)
        if (plain.isBlank()) return
        lifecycleScope.launch {
            ensureChatSpeech().speak(plain.take(SPEECH_MAX_CHARS)) {}
        }
    }

    /**
     * 订阅 LiveData/StateFlow 的变化以刷新界面。
     */
    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.companions.collect {
                        companions = it
                        renderHeader()
                    }
                }
                launch {
                    vm.activeCompanion.collect {
                        // 角色在设置页被删掉了：这一页没有主人，自己关掉回消息列表，
                        // 否则会停在一个「查不到角色」的空聊天页上（发送必然失败）
                        if (it == null && companionLoaded) {
                            finish()
                            return@collect
                        }
                        if (it != null) companionLoaded = true
                        active = it
                        val id = it?.id ?: companionId
                        adapter.companionId = id
                        adapter.companionAvatarRef = it?.avatarUri
                        renderHeader()
                    }
                }
                launch {
                    vm.messages.collect {
                        messages = it
                        // 基线判定见 SpeechBaseline：空的首帧不能当基线，否则历史会被念出来。
                        // 连发拆出的几条一起攒着，等最后一条落库后合并播报。
                        queueSpeech(speechBaseline.consumeAll(it))
                        renderMessages()
                    }
                }
                launch {
                    vm.generation.collect {
                        generation = it
                        // 标题栏名字要跟着生成状态切换，不能等角色/prefs 变化才重绘
                        renderHeader()
                        renderGeneration()
                        renderMessages()
                    }
                }
                launch {
                    vm.silenceActive.collect {
                        // 已读落点由 renderMessages 统一按「沉默中 + 最新用户消息」算，
                        // 避免这里直接设布尔值时旧消息不重绑、残留已读标记。
                        renderMessages()
                    }
                }
                launch {
                    // 消息里存的是附件 id，这里拿到 id → 路径映射后才能把图片真的画出来。
                    vm.attachments.collect {
                        adapter.attachmentPaths = it
                    }
                }
                launch {
                    vm.pendingAttachments.collect { pending ->
                        // 缩略图解码放 IO：大图即使降采样也要读一次文件，别卡住主线程。
                        val thumbs = withContext(Dispatchers.IO) {
                            pending.filter { !it.isFile }.associateWith { p ->
                                ImageMessages.load(p.localPath, 192)
                            }
                        }
                        renderPendingAttachments(pending, thumbs)
                        saveDraftAttachments()
                        updateSendState()
                    }
                }
            }
        }
    }

    /**
     * 待发附件统一渲染成一个横向预览框：照片是缩略图，文件是卡片，右上角叉号各自单独删除。
     *
     * 为什么单列表而不是照片 / 文件各一行：用户要的是「一行看完」，多一行就多一次上下扫视；
     * 卡片宽度固定、横向滚动，10 张图也不会把输入区顶高。
     */
    private fun renderPendingAttachments(
        pending: List<ChatViewModel.PendingAttachment>,
        thumbs: Map<ChatViewModel.PendingAttachment, android.graphics.Bitmap?>,
    ) {
        val row = binding.pendingImageRow
        row.removeAllViews()
        binding.pendingImageScroll.isVisible = pending.isNotEmpty()
        pending.forEach { item ->
            if (item.isFile) {
                val card = ItemPendingFileBinding.inflate(layoutInflater, row, false)
                val doc = item.doc!!
                card.pendingFileName.text = doc.name
                card.pendingFileMeta.text = buildFileMeta(item)
                card.btnRemovePending.setOnClickListener { vm.removePendingAttachment(item.attachmentId) }
                card.root.setOnClickListener { previewPendingAttachment(item) }
                row.addView(card.root)
            } else {
                val card = ItemPendingImageBinding.inflate(layoutInflater, row, false)
                thumbs[item]?.let { card.pendingThumb.setImageBitmap(it) }
                card.btnRemovePending.setOnClickListener { vm.removePendingAttachment(item.attachmentId) }
                card.root.setOnClickListener { previewPendingAttachment(item) }
                row.addView(card.root)
            }
        }
    }

    /** 点待发缩略图 / 文件卡片：走和聊天记录里一样的预览，不打断输入状态。 */
    private fun previewPendingAttachment(item: ChatViewModel.PendingAttachment) {
        if (item.isFile) {
            runCatching { startActivity(FilePreviewActivity.intent(this, item.localPath)) }
                .onFailure { Toast.makeText(this, "这个文件打不开了", Toast.LENGTH_SHORT).show() }
        } else {
            ImagePreviewDialog.show(this, item.localPath)
        }
    }

    /** 文件卡片副标题：类型 + 大小，PDF 额外标页数（超过上限时说明只读前 10 页）。 */
    private fun buildFileMeta(item: ChatViewModel.PendingAttachment): String {
        val doc = item.doc ?: return ""
        val type = doc.name.substringAfterLast('.', "").uppercase().ifBlank { doc.kind.name }
        val size = runCatching { File(item.localPath).length() }.getOrDefault(0)
        val sizeText = when {
            size >= 1024 * 1024 -> "${size / (1024 * 1024)}MB"
            size >= 1024 -> "${size / 1024}KB"
            else -> "${size}B"
        }
        val pageText = if (doc.kind == com.rabbitc.aicompanion.core.files.FileDoc.Kind.PDF && doc.pages > 0) {
            if (doc.pages > com.rabbitc.aicompanion.core.files.PdfRasterizer.MAX_PAGES) {
                " · 共 ${doc.pages} 页，读前 ${com.rabbitc.aicompanion.core.files.PdfRasterizer.MAX_PAGES} 页"
            } else " · ${doc.pages} 页"
        } else ""
        return "$type | $sizeText$pageText"
    }

    /**
     * 渲染标题栏。
     */
    private fun renderHeader() {
        val c = active
        // 生成期间标题栏的「名字」让位给输入中提示，像真人聊天一样告诉用户对方正在打字；
        // 生成结束 / 中断后恢复真实备注。这里只改显示，消息里的 senderName 快照不动。
        binding.title.text = if (generation.generating) {
            getString(R.string.typing_title)
        } else {
            c?.name ?: "聊天"
        }
        // 关系类型可藏：藏起来时空副标题不占位，名字独占标题栏（点副标题进关系页的入口也随之消失）。
        // 生成期间标题让位给「正在输入中」，关系副标题一并隐藏，避免两行提示叠在一起。
        binding.subtitle.isVisible = showRelationKind && !generation.generating
        binding.subtitle.text = when {
            c == null -> "还没有角色"
            else -> {
                // 聊天标题栏只显示关系类型（称谓），好感度收进关系页——标题栏是浏览入口，不承载数值
                val p = com.rabbitc.aicompanion.core.relation.RelationCodec.read(c.personalityJson)
                val profile = if (c.personalityJson.contains("\"${RelationProfile.KEY_KIND}\"")) {
                    p
                } else {
                    com.rabbitc.aicompanion.core.relation.RelationCodec
                        .legacyStageFrom(c.relationshipStage)
                }
                profile.kind.label
            }
        }
        binding.emptyHint.isVisible = messages.isEmpty() && !generation.generating
    }

    /** 加载更早消息前的锚点（第一条可见消息 id + 顶部偏移），渲染完把视线放回同一条。 */
    private var pendingScrollAnchor: Pair<Long, Int>? = null
    private var loadingOlder = false

    /**
     * 首次进入聊天页：第一帧消息到齐后先滚到最新一条。
     * ViewModel 挂在 Application 上复用后，重进页面时 messages 会立即发射已有数据，
     * 若不主动滚，视线就停在中间。滚一次后交还给「上滑锚点 / 生成跟随」逻辑。
     */
    private var pendingInitialScroll = true

    /**
     * 消息懒加载：滑到列表顶部时往前翻 30 条。
     *
     * 两个触发时机都要留：
     * 1. 上滑过程中（dy < 0）第一条可见项接近顶部——这时翻页最跟手；
     * 2. 滚动停下来（IDLE）时再补一次——列表已经顶到头之后继续拖不再产生 dy<0，
     *    只看 onScrolled 会出现「滑到顶了却纹丝不动」。
     *
     * 翻页期间加锁防止连翻。新消息照旧滚到底，只有用户主动往上翻才保留位置
     * ——见两个 render 里的锚点恢复。
     */
    private fun setupLoadOlder() {
        binding.messageList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            /**
             * 列表滚动时回调。
             * 用于判断是否滚动到底部加载下一页。
             *
             * @param rv rv
             * @param dx 水平位移
             * @param dy 垂直位移
             */
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy < 0) tryLoadOlder(rv)
            }

            /**
             * 滚动状态变化时回调。
             *
             * @param rv rv
             * @param newState 新的滚动状态
             */
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) tryLoadOlder(rv)
            }
        })
    }

    /** 到顶且上面还有消息时往前翻一页，并记下锚点；否则什么都不做。 */
    private fun tryLoadOlder(rv: RecyclerView) {
        if (loadingOlder) return
        val lm = rv.layoutManager as? LinearLayoutManager ?: return
        val first = lm.findFirstVisibleItemPosition()
        if (first < 0 || first > 2) return
        // hasMore 在 ViewModel 里用 Eagerly 启动，这里读到的 value 才是实时值
        if (!vm.hasMore.value) return
        val anchor = adapter.currentList.getOrNull(first) ?: return
        pendingScrollAnchor = anchor.id to (lm.findViewByPosition(first)?.top ?: 0)
        loadingOlder = true
        vm.loadOlder()
    }

    /** submitList 完成后：有锚点就恢复视线，否则按原逻辑滚到底 / 跟随新消息。 */
    private fun restoreOrStick(items: List<MessageEntity>, stick: Boolean) {
        val anchor = pendingScrollAnchor
        if (anchor != null) {
            pendingScrollAnchor = null
            loadingOlder = false
            val index = items.indexOfFirst { it.id == anchor.first }
            if (index >= 0) {
                (binding.messageList.layoutManager as? LinearLayoutManager)
                    ?.scrollToPositionWithOffset(index, anchor.second)
                // 翻页完成：这次不跟随新消息，保留用户正在看的位置
                return
            }
            // 锚点被清洗掉了也别滚到底——保持当前位置比跳走好
            return
        }
        // 首次进入：先滚到最新一条，消费掉标志。此时不能有锚点（重进页面不会有翻页锚点）。
        if (pendingInitialScroll && items.isNotEmpty()) {
            pendingInitialScroll = false
            binding.messageList.scrollToPosition(items.size - 1)
            return
        }
        if (stick && items.isNotEmpty()) binding.messageList.scrollToPosition(items.size - 1)
    }

    /**
     * 渲染消息。
     */
    private fun renderMessages() {
        // 沉默在 UI 上只表现为「已读」：占位消息连空行都不占，直接不进列表。
        val items = messages.filter {
            com.rabbitc.aicompanion.core.mood.MoodDirective.silenceNote(it.content) == null
        }.toMutableList()
        if (selectMode) retainSelection()
        // 流式临时气泡：按空行分段、id 用负数（不入库），只在生成期间上屏。
        // 正文落库后 ViewModel 会清空这些段，正式气泡无缝替换，绝不会同时出现两条。
        generation.streamBubbles.forEachIndexed { index, body ->
            if (body.isBlank()) return@forEachIndexed
            items += MessageEntity(
                id = -(index + 1L),
                conversationId = 0L, // 纯 UI 临时气泡，不入库
                role = "assistant",
                content = body,
            )
        }
        adapter.submitList(items) {
            // 列表提交后再定已读落点：只给最新一条真实用户消息挂「已读」，且仅在沉默期。
            // 放在 submitList 回调里，setter 的 notifyItemRangeChanged 才作用在新列表上，
            // 把旧消息残留的已读一并重绑清掉（连发多条时 DiffUtil 本不会重绑旧项）。
            adapter.readReceiptTargetId = if (vm.silenceActive.value) {
                items.lastOrNull { it.id > 0 && it.role == "user" }?.id ?: -1L
            } else -1L
            // 生成中有临时气泡时持续跟随底部，让用户看到气泡一段段长出来。
            restoreOrStick(items, stick = generation.generating || generation.streamBubbles.isNotEmpty())
        }
        binding.emptyHint.isVisible = items.isEmpty()
    }

    /**
     * 输入框彩虹边框只在会话活跃时出现：出错 > 生成中 > 一轮完成庆祝。
     * 空闲时还原普通背景，既不画彩带也不让动画空转；颜色从当前主题强调色派生，
     * 换配色后不用重进聊天页。
     */
    private fun updateInputBorder() {
        val generating = generation.generating
        val celebrated = wasGenerating && !generating && generation.error.isEmpty()
        wasGenerating = generating
        val state = when {
            generation.error.isNotEmpty() -> RainbowBorderDrawable.State.ERROR
            generating -> RainbowBorderDrawable.State.GENERATING
            celebrated -> RainbowBorderDrawable.State.CELEBRATE
            else -> RainbowBorderDrawable.State.IDLE
        }
        if (state == RainbowBorderDrawable.State.IDLE) {
            // 静止状态不显示跑马灯：停掉动画并把输入框还原成原来的背景。
            rainbowBorder?.stop()
            rainbowBorder = null
            binding.inputBox.background = normalInputBackground
            return
        }
        val border = rainbowBorder ?: run {
            val base = ContextCompat.getDrawable(this, R.drawable.bg_search)?.mutate()
                ?: return
            RainbowBorderDrawable(
                this,
                base,
                ThemeStyle.color(this, R.attr.mcAccent),
                resources.getDimension(R.dimen.tile_radius) / 4f,
                resources.getDimension(R.dimen.search_radius),
            ).also {
                rainbowBorder = it
                binding.inputBox.background = it
                it.setFocused(binding.inputBox.isFocused)
                // 庆祝闪光播完一周期后由 Drawable 回调，此时重新求状态就会走上面的空闲分支。
                it.onCelebrateEnd = { updateInputBorder() }
            }
        }
        border.setState(state)
    }

    /**
     * 渲染生成状态。
     */
    private fun renderGeneration() {
        binding.errorRow.isVisible = generation.error.isNotEmpty()
        binding.errorText.text = generation.error
        updateInputBorder()
        binding.generatingBar.isVisible = generation.generating
        // 发送 / 停止 / 加号三者互斥，统一由 updateSendState 决定，
        // 别在这里单独设 btnSend 可见性，否则会盖掉「空输入显示加号」的规则。
        updateSendState()
    }

    /**
     * 发送Or选择图片。
     */
    private fun sendOrPickImage() {
        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    /**
     * 调系统相机拍照。先建好空文件再交给相机写入——TakePicture 要求目标 Uri 真实可写。
     * FileProvider 把私有文件临时授权给相机 App，拍完授权即失效，照片仍是我们的本地附件。
     */
    private fun takePhoto() {
        val dir = File(filesDir, "camera").apply { mkdirs() }
        val photo = File(dir, "photo_${System.currentTimeMillis()}.jpg")
        val uri = runCatching {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", photo)
        }.getOrNull()
        if (uri == null) {
            Toast.makeText(this, "相机启动失败", Toast.LENGTH_SHORT).show()
            return
        }
        pendingCameraUri = uri
        runCatching { takePictureLauncher.launch(uri) }.onFailure {
            pendingCameraUri = null
            photo.delete()
            Toast.makeText(this, "没有可用的相机应用", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 选文件发给角色。
     *
     * MIME 故意放开成任意类型：大量文件管理器把 .docx / .xlsx 报成 application/octet-stream，
     * 按 MIME 过滤会让用户在选文件时根本看不到自己的文档。支持与否改为**按后缀**在
     * [com.rabbitc.aicompanion.core.files.FileTextExtractor.isSupported] 里判断，选错了给提示。
     */
    private fun pickFile() {
        filePicker.launch(arrayOf("*/*"))
    }

    /**
     * 微信式输入区：同一格里「+ / 发送 / 停止」三选一。
     * 生成中显示「停止」；否则有文字或待发附件时把「+」原位切成绿色「发送」，
     * 输入为空时退回「+」。三者互斥，按钮不跳位。
     */
    private fun updateSendState() {
        val hasContent = binding.inputBox.text.isNotBlank() || vm.pendingAttachments.value.isNotEmpty()
        binding.btnStop.isVisible = generation.generating
        binding.btnSend.isVisible = !generation.generating && hasContent
        binding.btnMore.isVisible = !generation.generating && !hasContent
        binding.btnSend.isEnabled = hasContent
        binding.btnSend.alpha = if (hasContent) 1f else 0.35f
    }

    // ---------- 聊天背景 ----------

    /**
     * 背景的选择和自定义图都存在 `app_settings` / `files/backgrounds` 里，统一由
     * [ChatBackgrounds] 管；这里只负责「读出来刷到消息区」。
     *
     * 换背景的入口在配色样式页和聊天设置页，回来后 [onResume] 会再调一次本方法。
     */
    private fun loadBackground() {
        lifecycleScope.launch {
            val saved = ChatBackgrounds.readIndex { key ->
                db.appSettingsDao().get(key)?.value
            }
            ChatBackgrounds.applyTo(this@ChatActivity, binding.chatArea, saved)
        }
    }

    // ---------- 表情 ----------

    /** 表情面板：一行 6 个，整体居中；点一下插入到光标位置。 */
    private fun showEmojiPicker() {
        val emojis = arrayOf(
            "😊", "🥰", "😘", "😳", "😭", "😴", "😤", "🤔",
            "😂", "🙈", "🤗", "😏", "😌", "🥺", "😅", "😇",
            "💗", "💔", "❤️", "🔥", "✨", "🌙", "🌸", "🍰",
            "☕", "🎵", "🐱", "🌧️", "🎁", "👀", "👍", "🙏",
        )
        val density = resources.displayMetrics.density
        val cell = (44 * density).toInt()
        val gap = (3 * density).toInt()
        val cells = mutableListOf<android.widget.TextView>()

        /**
         * newCell相关处理。
         *
         * @param emoji emoji
         * @return android.widget.TextView 类型结果
         */
        fun newCell(emoji: String): android.widget.TextView =
            android.widget.TextView(this).apply {
                text = emoji
                textSize = 22f
                gravity = android.view.Gravity.CENTER
                layoutParams = android.widget.LinearLayout.LayoutParams(cell, cell).apply {
                    marginStart = gap
                    marginEnd = gap
                }
            }

        // 每行 6 个的横向容器，行内居中；最后一行用透明格子补齐，保持列对齐
        val column = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
        }
        emojis.toList().chunked(EMOJI_PER_ROW).forEach { chunk ->
            val row = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            chunk.forEach { emoji ->
                val cellView = newCell(emoji)
                cells += cellView
                row.addView(cellView)
            }
            repeat(EMOJI_PER_ROW - chunk.size) {
                row.addView(newCell("").apply { alpha = 0f })
            }
            column.addView(row)
        }

        val scroll = android.widget.ScrollView(this).apply {
            setPadding(0, gap, 0, gap)
            addView(
                column,
                android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        val dialog = MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("插入表情")
            .setView(scroll)
            .setNegativeButton("关闭", null)
            .create()

        cells.forEach { view ->
            view.setOnClickListener {
                val box = binding.inputBox
                val at = box.selectionStart.coerceAtLeast(0)
                box.text.insert(at, view.text)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    // ---------- 消息操作 ----------

    /**
     * 长按菜单：复制 / 引用 / 收藏 / 多选 /（重新生成）/ 删除。
     *
     * system 提示只留删除。
     */
    private fun showMessageActions(msg: MessageEntity, anchor: View) {
        if (msg.id <= 0) return
        val items = mutableListOf<MessageActionPopup.Item>()
        val copyText = plainText(msg)
        val isSystem = msg.role == "system"

        if (!isSystem && copyText.isNotBlank()) {
            items += MessageActionPopup.Item("复制", R.drawable.ic_copy) { copyToClipboard(copyText) }
        }
        if (!isSystem) {
            items += MessageActionPopup.Item("引用", R.drawable.ic_quote) { startQuote(msg) }
            items += MessageActionPopup.Item("转发", R.drawable.ic_forward) { startForward(listOf(msg.id)) }
            items += MessageActionPopup.Item("收藏", R.drawable.ic_heart) { favorite(msg) }
            items += MessageActionPopup.Item("多选", R.drawable.ic_multi_select) { enterSelectMode(msg.id) }
        }
        if (msg.role == "assistant") {
            items += MessageActionPopup.Item("重新生成", R.drawable.ic_retry) { vm.retryLast() }
        }
        items += MessageActionPopup.Item("删除", R.drawable.ic_delete) { vm.deleteMessage(msg) }
        MessageActionPopup.show(this, binding.messageList, anchor, items)
    }

    // ---------- 引用 ----------

    /** 点「引用」：输入框上方出现引用预览，发出去的消息会带上这份快照。 */
    private fun startQuote(msg: MessageEntity) {
        val content = displayText(msg)
        if (content.isBlank()) {
            Toast.makeText(this, "这条消息没有可以引用的文字", Toast.LENGTH_SHORT).show()
            return
        }
        val quote = QuoteSnapshot(
            messageId = msg.id,
            sender = senderLabel(msg),
            time = msg.createdAt,
            content = content.take(600),
        )
        pendingQuote = quote
        binding.quotePreview.isVisible = true
        binding.quotePreviewName.text = "引用 ${quote.sender}"
        binding.quotePreviewText.text = quote.content
        binding.inputBox.requestFocus()
    }

    /**
     * 清空引用。
     */
    private fun clearQuote() {
        pendingQuote = null
        binding.quotePreview.isVisible = false
        binding.quotePreviewName.text = ""
        binding.quotePreviewText.text = ""
    }

    /** 点引用块：滚到被引用的原消息；原消息已删就提示。 */
    private fun jumpToQuote(msg: MessageEntity) {
        val targetId = msg.quoteId
        if (targetId <= 0) return
        val index = adapter.currentList.indexOfFirst { it.id == targetId }
        if (index < 0) {
            Toast.makeText(this, "原消息已删除，引用内容只能在这里看", Toast.LENGTH_SHORT).show()
            return
        }
        (binding.messageList.layoutManager as? LinearLayoutManager)
            ?.scrollToPositionWithOffset(index, binding.messageList.height / 3)
    }

    /**
     * 消息展示 / 引用用的正文：剥掉关系、情绪哨兵和画图围栏；
     * 带图片或文件时把 `[图片]` / `[文件]` 一起带上——引用和收藏都要让 AI 与用户知道
     * 「这条里还有图 / 文件」，而不是只剩一行文字。
     */
    private fun displayText(msg: MessageEntity): String {
        val rich = RichContent.parse(
            com.rabbitc.aicompanion.core.relation.RelationDirective.parseAndStrip(msg.content).first,
        )
        val text = rich.text.trim()
        val paths = msg.attachmentIds.split(",")
            .mapNotNull { it.trim().toLongOrNull() }
            .mapNotNull { attachmentPath(it) }
        // AI 画的图在 content 的代码围栏里；用户发的图 / 文件在附件表里
        val hasImage = rich.blocks.isNotEmpty() || paths.any { FileCards.isImage(it) }
        val hasFile = paths.any { !FileCards.isImage(it) }
        val marker = buildList {
            if (hasImage) add("[图片]")
            if (hasFile) add("[文件]")
        }.joinToString(" ")
        return when {
            text.isBlank() -> marker
            marker.isBlank() -> text
            else -> "$text $marker"
        }
    }

    /** 附件 id → 本地路径。 */
    private fun attachmentPath(id: Long): String? = vm.attachments.value[id]

    /** 只取真正可读的文字：用于「复制」——不把 [图片] 这种占位当内容。 */
    private fun plainText(msg: MessageEntity): String =
        RichContent.parse(
            com.rabbitc.aicompanion.core.relation.RelationDirective.parseAndStrip(msg.content).first,
        ).text.trim()

    /** 引用抬头 / 收藏夹里显示的发信人。 */
    private fun senderLabel(msg: MessageEntity): String = when {
        msg.role == "user" -> UserPrefs.nickname(this).ifBlank { "我" }
        else -> active?.name ?: msg.senderName.ifBlank { "Ta" }
    }

    /**
     * 复制To剪贴板。
     *
     * @param text 文本内容
     */
    private fun copyToClipboard(text: String) {
        getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("message", text))
    }

    // ---------- 收藏 ----------

    /**
     * 收藏相关处理。
     *
     * @param msg 消息
     */
    private fun favorite(msg: MessageEntity) {
        val content = displayText(msg)
        if (content.isBlank()) {
            Toast.makeText(this, "这条消息没有可以收藏的内容", Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            if (db.favoriteDao().countByMessage(msg.id) > 0) {
                Toast.makeText(this@ChatActivity, "已经收藏过了", Toast.LENGTH_SHORT).show()
                return@launch
            }
            db.favoriteDao().insert(
                FavoriteEntity(
                    messageId = msg.id,
                    conversationId = msg.conversationId,
                    role = msg.role,
                    senderName = senderLabel(msg),
                    content = content,
                    createdAt = msg.createdAt,
                ),
            )
            Toast.makeText(this@ChatActivity, "已收藏，可在消息页「收藏」里查看", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 把一条收藏发进当前会话。
     *
     * 走正常的发送链路 [vm.send]，
     * 所以模型会像收到普通消息一样回应。气泡用引用块样式展示「引用收藏 · 发送者」，
     * 正文是收藏快照里的内容（见 [FavoriteSend]）。
     *
     * 收藏夹里的快照可能已经被删：查不到就提示一句，不静默失败。
     */
    private fun sendFavorite(favoriteId: Long) {
        lifecycleScope.launch {
            val favorite = db.favoriteDao().getById(favoriteId)
            if (favorite == null) {
                Toast.makeText(this@ChatActivity, "这条收藏已经不在了", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val text = FavoriteSend.body(favorite.content)
            if (text.isEmpty()) {
                Toast.makeText(this@ChatActivity, "这条收藏没有可发送的内容", Toast.LENGTH_SHORT).show()
                return@launch
            }
            // 走引用块渲染：气泡里先一块「引用收藏 · 小圆」的抬头，下面是收藏正文，
            // 和手动引用消息长得一样；引用块的 messageId=0，点了不会跳原消息。
            val quote = FavoriteSend.quote(favorite)
            // 空会话里发第一条：没有历史可以当基线，回过来这条要能读出来
            if (messages.isEmpty()) speechBaseline.startFresh()
            vm.send(text, quote)
        }
    }

    // ---------- 多选 ----------

    /**
     * 进入SelectMode。
     *
     * @param initialId 初始选中项标识
     */
    private fun enterSelectMode(initialId: Long) {
        if (selectMode) return
        closeMorePanel()
        selectMode = true
        selectedIds.clear()
        if (initialId > 0) selectedIds.add(initialId)
        // 输入区被操作栏顶掉，先把键盘收起来，免得它压着新出现的操作栏
        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(binding.inputBox.windowToken, 0)
        binding.inputArea.isVisible = false
        binding.selectBar.isVisible = true
        adapter.setSelectMode(true)
        syncSelection()
    }

    /**
     * 退出SelectMode。
     */
    private fun exitSelectMode() {
        if (!selectMode) return
        selectMode = false
        selectedIds.clear()
        binding.inputArea.isVisible = true
        binding.selectBar.isVisible = false
        adapter.setSelectMode(false)
        syncSelection()
    }

    /**
     * 切换Select。
     *
     * @param msg 消息
     */
    private fun toggleSelect(msg: MessageEntity) {
        if (!selectMode || msg.id <= 0) return
        if (!selectedIds.remove(msg.id)) selectedIds.add(msg.id)
        syncSelection()
    }

    /** 消息刷新 / 删除后，丢掉已经不在会话里的勾选，避免批量操作打到看不见的消息。 */
    private fun retainSelection() {
        val valid = messages.map { it.id }.toSet()
        if (selectedIds.retainAll(valid)) syncSelection()
    }

    /**
     * 同步选中态。
     */
    private fun syncSelection() {
        val ids = selectedIds.toSet()
        adapter.setSelectedIds(ids)
        if (!selectMode) return
        binding.selectInfo.text = "已选 ${ids.size} 项"
        val enabled = ids.isNotEmpty()
        listOf(binding.btnCopySelected, binding.btnForwardSelected, binding.btnDeleteSelected).forEach {
            it.isEnabled = enabled
            it.alpha = if (enabled) 1f else 0.4f
        }
    }

    /** 全选当前会话里可以操作的消息；已经全选时再点一次取消。 */
    private fun selectAllMessages() {
        val all = messages.filter {
            it.id > 0 && it.role != "system" &&
                com.rabbitc.aicompanion.core.mood.MoodDirective.silenceNote(it.content) == null
        }.map { it.id }.toSet()
        if (selectedIds.containsAll(all)) {
            selectedIds.clear()
        } else {
            selectedIds.clear()
            selectedIds.addAll(all)
        }
        syncSelection()
    }

    /**
     * 复制选中项消息。
     */
    private fun copySelectedMessages() {
        val picked = messages.filter {
            it.id in selectedIds && it.role != "system" &&
                com.rabbitc.aicompanion.core.mood.MoodDirective.silenceNote(it.content) == null
        }
        val texts = picked.map { plainText(it) }.filter { it.isNotBlank() }
        if (texts.isEmpty()) {
            Toast.makeText(this, "选中的消息没有文字可复制", Toast.LENGTH_SHORT).show()
            return
        }
        copyToClipboard(texts.joinToString("\n"))
        Toast.makeText(this, "已复制 ${texts.size} 条消息", Toast.LENGTH_SHORT).show()
        exitSelectMode()
    }

    /**
     * 确认Delete选中项。
     */
    private fun confirmDeleteSelected() {
        val ids = selectedIds.toList()
        if (ids.isEmpty()) {
            Toast.makeText(this, "先勾选消息", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除所选消息")
            .setMessage("将删除 ${ids.size} 条消息，无法恢复。")
            .setPositiveButton("删除") { _, _ ->
                vm.deleteMessages(ids)
                exitSelectMode()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---------- 转发聊天记录 ----------

    /** 长按菜单 / 多选栏的「转发」：先把选中的消息压成快照，再交给选择聊天页。 */
    private fun startForward(ids: List<Long>) {
        val picked = messages.filter { it.id in ids && it.id > 0 }
            .sortedBy { it.createdAt }
        if (picked.isEmpty()) {
            Toast.makeText(this, "先勾选消息", Toast.LENGTH_SHORT).show()
            return
        }
        val title = ForwardSnapshot.singleTitle(active?.name ?: "Ta")
        val items = picked.map { msg ->
            val paths = msg.attachmentIds.split(",")
                .mapNotNull { it.trim().toLongOrNull() }
                .mapNotNull { attachmentPath(it) }
            val hasImage = paths.any { FileCards.isImage(it) }
            val hasFile = paths.any { !FileCards.isImage(it) }
            val isForward = msg.role == ForwardSnapshot.ROLE
            // 头像引用一并存进快照：转发详情页照此显示真实头像，不依赖查库。
            val senderAvatarRef = if (msg.role != "user") active?.avatarUri.orEmpty() else ""
            ForwardItem(
                sender = senderLabel(msg),
                mine = isForward || msg.role == "user",
                avatarRef = senderAvatarRef,
                at = msg.createdAt,
                text = if (isForward) {
                    ForwardSnapshot.decode(msg.content)?.title ?: "[记录]"
                } else {
                    plainText(msg)
                },
                hasImage = hasImage,
                hasFile = hasFile,
                hasRecord = isForward,
            )
        }
        val snapshot = ForwardSnapshot(title = title, items = items)
        exitSelectMode()
        startActivity(ForwardPickActivity.intent(this, ForwardSnapshot.encode(snapshot)))
    }

    /** 点聊天气泡里的转发卡片：进只读详情页。 */
    private fun openForwardDetail(content: String) {
        startActivity(ForwardDetailActivity.intent(this, content))
    }

    // ---------- 跳转主界面二级页 ----------

    /**
     * 打开关系页（曲线 / 改类型 / 手调好感度 / 锁定）。
     *
     * 两个入口：工具条的关系图标、聊天页顶栏的头像。
     */
    private fun openRelation() {
        if (companionId > 0) {
            startActivity(com.rabbitc.aicompanion.ui.relation.RelationActivity.intent(this, companionId))
        }
    }

    /** 点文件进独立预览页：图片/PDF 看画面，文档看抽取的文字，还能另存到本机。 */
    private fun showFileHint(path: String) {
        startActivity(FilePreviewActivity.intent(this, path))
    }

    /**
     * 页面或视图销毁时释放资源、解绑监听。
     * 防止监听器持有引用造成泄漏。
     */
    override fun onDestroy() {
        SystemPermissionRequester.unregister()
        // 先摘掉庆祝回调：stop() 会 cancel 动画，别让它反过来再改已销毁页面的背景。
        rainbowBorder?.let {
            it.onCelebrateEnd = null
            it.stop()
        }
        rainbowBorder = null
        cancelPendingSpeech()
        chatSpeech?.destroy()
        chatSpeech = null
        binding.messageList.adapter = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_COMPANION_ID = "companionId"
        private const val EMOJI_PER_ROW = 6
        /** 插件面板图标渲染边长（px）：按 3x 密度取，避免矢量位图化后发糊。 */
        private const val ICON_PX = 96
        /** 匹配插件棋盘 SVG 的 data-board-game 标记，决定点开是否进画布页。 */
        private val BOARD_ATTR = Regex("""data-board-game\s*=\s*["'](\w+)["']""")
        /** 大于连发气泡的 900ms 间隔，确保最后一条落库后才开始念。 */
        private const val SPEECH_MERGE_DELAY_MS = 1_200L
        /** 合并播报的上限，防止一次超长输出把 TTS 引擎卡住。 */
        private const val SPEECH_MAX_CHARS = 4_000

        /**
         * 打开单聊。
         *
         * 只传角色，不传会话：一个角色只有一段会话，会话由角色反查（见 [ChatViewModel]）。
         */
        fun intent(context: Context, companionId: Long): Intent =
            Intent(context, ChatActivity::class.java)
                .putExtra(EXTRA_COMPANION_ID, companionId)
    }

    /**
     * 聊天页返回上一页。
     * ...
     */
    private fun goBack() {
        if (isTaskRoot) {
            startActivity(Intent(this, MainActivity::class.java))
        }
        finish()
    }
}
