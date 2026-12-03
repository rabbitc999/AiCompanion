package com.rabbitc.aicompanion.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Toast
import android.view.View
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.MainActivity
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.AppSettingsEntity
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.ConversationEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.databinding.ActivityChatBinding
import com.rabbitc.aicompanion.databinding.DialogConversationsBinding
import com.rabbitc.aicompanion.databinding.ItemConversationBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 单聊页（独立 Activity，参考 QQ 单聊）。
 *
 * 布局见 `res/layout/activity_chat.xml`：标题栏（头像 / 名字 / 关系阶段 / 换背景）
 * + 消息区（背景可切换）+ 输入区（输入框 / 发送 / 停止 / 底部工具条）。
 */
class ChatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatBinding
    private lateinit var db: AppDatabase

    private val companionId: Long by lazy { intent.getLongExtra(EXTRA_COMPANION_ID, 0L) }
    private val conversationId: Long by lazy { intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L) }

    private val vm: ChatViewModel by lazy {
        ViewModelProvider(
            this,
            ChatViewModel.factory(this, companionId, conversationId),
        )[ChatViewModel::class.java]
    }

    private val adapter = MessageAdapter(
        onLongPress = { showMessageActions(it) },
        onOpenImage = { path -> ImagePreviewDialog.show(this, path) },
        onOpenBlock = { block -> HtmlPreview.showFullScreen(this, block) },
    )

    private var messages: List<MessageEntity> = emptyList()
    private var generation = ChatViewModel.GenerationState()
    private var active: CompanionEntity? = null
    private var companions: List<CompanionEntity> = emptyList()
    private var conversations: List<ConversationEntity> = emptyList()

    private val photoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { vm.addImageAttachment(this, it) }
    }

    /** 选一张图当聊天背景。 */
    private val bgPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { saveCustomBackground(uri) }
            if (saved) {
                applyBackground(CUSTOM_INDEX)
                persistBackground(CUSTOM_INDEX)
            } else {
                Toast.makeText(this@ChatActivity, "这张图片读取失败，换一张试试", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)

        MetroInsets.padHead(binding.headBar)
        // 底部同时避让导航栏与输入法：键盘弹起时输入框贴在键盘上
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, maxOf(bars.bottom, ime))
            insets
        }

        binding.messageList.layoutManager = LinearLayoutManager(this)
        binding.messageList.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSend.setOnClickListener {
            vm.send(binding.inputBox.text.toString())
            binding.inputBox.setText("")
        }
        binding.btnStop.setOnClickListener { vm.stop() }
        binding.btnErrorClose.setOnClickListener { vm.clearError() }
        binding.btnRetry.setOnClickListener { vm.retryLast() }
        binding.btnPickImage.setOnClickListener {
            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.btnEmoji.setOnClickListener { showEmojiPicker() }
        binding.btnSessions.setOnClickListener { showConversations() }
        binding.btnMemory.setOnClickListener { openMain(R.id.memoryFragment) }
        binding.btnSoul.setOnClickListener { openMain(R.id.soulFragment) }
        binding.btnBackground.setOnClickListener { showBackgroundPicker() }
        binding.btnClearAttachment.setOnClickListener {
            vm.pendingAttachments.value.forEach { vm.removePendingAttachment(it.attachmentId) }
        }
        binding.inputBox.doAfterTextChanged { updateSendState() }

        observe()
        loadBackground()
    }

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
                        active = it
                        val id = it?.id ?: companionId
                        adapter.companionId = id
                        adapter.companionAvatarRef = it?.avatarUri
                        AvatarLoader.bind(binding.avatar, id, it?.avatarUri)
                        renderHeader()
                    }
                }
                launch {
                    vm.messages.collect {
                        messages = it
                        renderMessages()
                    }
                }
                launch { vm.conversations.collect { conversations = it } }
                launch {
                    vm.generation.collect {
                        generation = it
                        renderGeneration()
                        renderMessages()
                    }
                }
                launch {
                    // 消息里存的是附件 id，这里拿到 id → 路径映射后才能把图片真的画出来
                    vm.attachments.collect { adapter.attachmentPaths = it }
                }
                launch {
                    vm.pendingAttachments.collect {
                        binding.attachmentRow.isVisible = it.isNotEmpty()
                        binding.attachmentText.text = "已选 ${it.size} 张图片，将随下一条消息发送"
                        updateSendState()
                    }
                }
            }
        }
    }

    private fun renderHeader() {
        val c = active
        binding.title.text = c?.name ?: "聊天"
        binding.subtitle.text = when {
            c == null -> "还没有角色"
            else -> "${c.relationshipStage}"
        }
        binding.emptyHint.isVisible = messages.isEmpty() && !generation.generating
    }

    private fun renderMessages() {
        val items = messages.toMutableList()
        if (generation.generating) {
            val text = generation.streamingText.ifBlank { if (generation.thinking) "…" else "…" }
            items += MessageEntity(id = -1, conversationId = 0, role = "assistant", content = text)
        }
        adapter.submitList(items) {
            if (items.isNotEmpty()) binding.messageList.scrollToPosition(items.size - 1)
        }
        binding.emptyHint.isVisible = items.isEmpty()
    }

    private fun renderGeneration() {
        binding.errorRow.isVisible = generation.error.isNotEmpty()
        binding.errorText.text = generation.error
        binding.generatingBar.isVisible = generation.generating
        binding.btnStop.isVisible = generation.generating
        binding.btnSend.isVisible = !generation.generating
        updateSendState()
    }

    private fun updateSendState() {
        val canSend = (binding.inputBox.text.isNotBlank() || vm.pendingAttachments.value.isNotEmpty()) &&
            !generation.generating
        binding.btnSend.isEnabled = canSend
        binding.btnSend.alpha = if (canSend) 1f else 0.35f
    }

    // ---------- 聊天背景 ----------

    private fun loadBackground() {
        lifecycleScope.launch {
            val saved = db.appSettingsDao().get(KEY_BG)?.value?.toIntOrNull() ?: 0
            applyBackground(saved)
        }
    }

    private fun persistBackground(index: Int) {
        lifecycleScope.launch {
            db.appSettingsDao().put(AppSettingsEntity(KEY_BG, index.toString()))
        }
    }

    private fun applyBackground(index: Int) {
        if (index == CUSTOM_INDEX) {
            val bitmap = loadCustomBackground()
            if (bitmap != null) {
                binding.chatArea.background = BitmapDrawable(resources, bitmap).apply {
                    gravity = Gravity.FILL
                }
                return
            }
        }
        val res = BACKGROUNDS.getOrElse(index) { BACKGROUNDS[0] }
        runCatching { binding.chatArea.setBackgroundResource(res) }
    }

    private fun showBackgroundPicker() {
        val names = arrayOf(
            "默认（浅灰）", "蓝色渐变", "粉色渐变", "绿色渐变", "紫色渐变", "从相册选一张…",
        )
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("聊天背景")
            .setItems(names) { _, which ->
                if (which == CUSTOM_INDEX) {
                    bgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } else {
                    applyBackground(which)
                    persistBackground(which)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun backgroundFile(): File =
        File(File(filesDir, "backgrounds"), "chat_bg.jpg")

    /** 自定义背景：按屏幕宽度降采样后存成 jpg，避免把几 MB 原图塞进内存。 */
    private fun saveCustomBackground(uri: android.net.Uri): Boolean = runCatching {
        val maxWidth = resources.displayMetrics.widthPixels.coerceAtLeast(1080)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return false

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return false

        val dest = backgroundFile()
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        bitmap.recycle()
        true
    }.getOrDefault(false)

    private fun loadCustomBackground(): Bitmap? {
        val file = backgroundFile()
        if (!file.exists()) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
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

    // ---------- 会话管理 ----------

    private fun showConversations() {
        val dialogBinding = DialogConversationsBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("会话管理")
            .setView(dialogBinding.root)
            .setNegativeButton("关闭", null)
            .create()

        dialogBinding.btnNewConversation.setOnClickListener {
            vm.newConversation()
            dialog.dismiss()
        }
        dialogBinding.emptyHint.isVisible = conversations.isEmpty()
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        conversations.forEach { conv ->
            val row = ItemConversationBinding.inflate(layoutInflater, dialogBinding.conversationList, false)
            row.title.text = conv.title
            row.time.text = fmt.format(Date(conv.updatedAt))
            row.btnSwitch.setOnClickListener {
                vm.switchConversation(conv.id)
                dialog.dismiss()
            }
            row.btnDelete.setOnClickListener {
                vm.deleteConversation(conv.id)
                dialog.dismiss()
            }
            dialogBinding.conversationList.addView(row.root)
        }
        dialog.show()
    }

    // ---------- 消息操作 ----------

    private fun showMessageActions(msg: MessageEntity) {
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        labels += if (msg.favorite) "取消收藏" else "收藏"
        actions += { vm.toggleFavorite(msg) }

        labels += "复制"
        actions += {
            getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("message", msg.content))
        }

        if (msg.role == "assistant") {
            labels += "重新生成"
            actions += { vm.retryLast() }
        }
        if (msg.role == "user") {
            labels += "标记记忆"
            actions += { vm.markAsMemory(msg) }
        }

        labels += "删除这条消息"
        actions += { vm.deleteMessage(msg) }

        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("消息操作")
            .setItems(labels.toTypedArray()) { _, which -> actions[which].invoke() }
            .setNegativeButton("关闭", null)
            .show()
    }

    // ---------- 跳转主界面二级页 ----------

    private fun openMain(destinationId: Int) {
        startActivity(MainActivity.intentTo(this, destinationId))
    }

    override fun onDestroy() {
        binding.messageList.adapter = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_COMPANION_ID = "companionId"
        private const val EXTRA_CONVERSATION_ID = "conversationId"
        private const val KEY_BG = "chat_bg"
        private const val CUSTOM_INDEX = 5
        private const val EMOJI_PER_ROW = 6

        private val BACKGROUNDS = intArrayOf(
            R.color.qq_page_bg,
            R.drawable.bg_chat_1,
            R.drawable.bg_chat_2,
            R.drawable.bg_chat_3,
            R.drawable.bg_chat_4,
        )

        fun intent(context: Context, companionId: Long, conversationId: Long): Intent =
            Intent(context, ChatActivity::class.java)
                .putExtra(EXTRA_COMPANION_ID, companionId)
                .putExtra(EXTRA_CONVERSATION_ID, conversationId)
    }
}
