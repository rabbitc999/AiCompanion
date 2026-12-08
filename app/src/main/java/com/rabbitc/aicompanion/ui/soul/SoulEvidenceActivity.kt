package com.rabbitc.aicompanion.ui.soul

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.voice.SpeechText
import com.rabbitc.aicompanion.databinding.ActivitySoulEvidenceBinding
import com.rabbitc.aicompanion.databinding.ItemEvidenceMessageBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.avatar.UserAvatarStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 证据消息独立页：列出一条画像洞察所依据的消息，用和聊天一致的左右气泡展示。
 *
 * 原先是画像页里的纯文本弹窗，长证据列表挤在小窗里；改成完整页面后能滚动查看。
 * 消息内容走 [SpeechText.preview]（图片 / 画图源码用 [图片] 占位并限长），不展示原始标记。
 */
class SoulEvidenceActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySoulEvidenceBinding
    private val insightId: Long by lazy { intent.getLongExtra(EXTRA_INSIGHT_ID, 0L) }
    private val adapter = EvidenceAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivitySoulEvidenceBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnClose.setOnClickListener { finish() }
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter

        load()
    }

    private fun load() {
        lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                val db = AppDatabase.get(this@SoulEvidenceActivity)
                val insight = db.soulInsightDao().getById(insightId)
                    ?: return@withContext EvidenceData(emptyList(), 0L, null)
                // 头像和聊天页同源：角色 id + avatarUri 走 AvatarLoader，「我」走 UserAvatarStore
                val companion = db.companionDao().getById(insight.companionId)
                // 和 SoulViewModel.showEvidence 同一套解析：evidenceMessageIds 是 "[1,2,3]" 形式的 JSON 数组
                val ids = insight.evidenceMessageIds
                    .removePrefix("[").removeSuffix("]")
                    .split(",").mapNotNull { it.trim().toLongOrNull() }
                val messages = ids.mapNotNull { db.messageDao().getById(it) }
                EvidenceData(messages, insight.companionId, companion?.avatarUri)
            }
            binding.emptyHint.isVisible = data.messages.isEmpty()
            binding.list.isVisible = data.messages.isNotEmpty()
            adapter.companionId = data.companionId
            adapter.avatarRef = data.avatarRef
            adapter.submit(data.messages)
        }
    }

    private data class EvidenceData(
        val messages: List<MessageEntity>,
        val companionId: Long,
        val avatarRef: String?,
    )

    /** 精简气泡：用户靠右蓝气泡、角色靠左白气泡，样式资源与聊天气泡一致。 */
    private class EvidenceAdapter : RecyclerView.Adapter<EvidenceAdapter.VH>() {

        private var items: List<MessageEntity> = emptyList()
        var companionId: Long = 0L
        var avatarRef: String? = null

        fun submit(messages: List<MessageEntity>) {
            items = messages
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val binding = ItemEvidenceMessageBinding.inflate(
                LayoutInflater.from(parent.context), parent, false,
            )
            return VH(binding)
        }

        override fun onBindViewHolder(holder: VH, position: Int) =
            holder.bind(items[position], companionId, avatarRef)

        override fun getItemCount(): Int = items.size

        class VH(private val b: ItemEvidenceMessageBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(msg: MessageEntity, companionId: Long, avatarRef: String?) {
                val isUser = msg.role == "user"
                val text = SpeechText.preview(msg.content, 120)
                b.bubble.text = text
                b.bubble.setTextColor(
                    ContextCompat.getColor(
                        b.root.context,
                        if (isUser) R.color.white else R.color.qq_text,
                    ),
                )
                b.bubble.setBackgroundResource(
                    if (isUser) R.drawable.bg_bubble_user else R.drawable.bg_bubble_ai,
                )
                b.row.gravity = if (isUser) Gravity.END else Gravity.START
                b.bubbleContainer.gravity = if (isUser) Gravity.END else Gravity.START
                b.avatarAi.isVisible = !isUser
                b.avatarUser.isVisible = isUser
                // 和聊天页用同一套头像：AI 头像取角色 avatarUri，用户头像取本地自定义
                AvatarLoader.bind(b.avatarAi, companionId, avatarRef)
                UserAvatarStore.bind(b.avatarUser, b.root.context)
            }
        }
    }

    companion object {
        private const val EXTRA_INSIGHT_ID = "insightId"

        fun intent(context: Context, insightId: Long): Intent =
            Intent(context, SoulEvidenceActivity::class.java).putExtra(EXTRA_INSIGHT_ID, insightId)
    }
}
