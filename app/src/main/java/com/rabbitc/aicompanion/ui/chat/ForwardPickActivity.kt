package com.rabbitc.aicompanion.ui.chat

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.ChatListRow
import com.rabbitc.aicompanion.core.data.db.GroupListRow
import com.rabbitc.aicompanion.core.forward.ForwardSender
import com.rabbitc.aicompanion.core.forward.ForwardSnapshot
import com.rabbitc.aicompanion.core.forward.ForwardTarget
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.user.UserPrefs
import com.rabbitc.aicompanion.databinding.ActivityForwardPickBinding
import com.rabbitc.aicompanion.databinding.ItemForwardContactBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.avatar.AvatarPresets
import com.rabbitc.aicompanion.ui.avatar.UserAvatarStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 转发的「选择聊天」页：单聊 / 群聊都列，支持单选和多选。
 *
 * - 单选：点一行立刻发送并返回（对应微信「选择聊天 → 点一下就转发」）；
 * - 多选：右上角切「多选」，勾选后点「完成(N)」一次发到多个会话；
 * - 「从联系人选择」走 [ForwardContactsActivity]，按通讯录 A-Z 分组，不显示最近转发。
 *
 * 落库在这里完成：收到的是转发快照 content（消息里存的那串），选中目标后
 * [ForwardSender.send] 写一条转发消息；转发到群聊时本页还会起一轮编排，
 * 让群里其他 AI 立刻接话（单聊转发不主动起轮，等用户追问）。
 */
class ForwardPickActivity : AppCompatActivity() {

    private lateinit var binding: ActivityForwardPickBinding
    private lateinit var db: AppDatabase
    private var singles: List<ChatListRow> = emptyList()
    private var groups: List<GroupListRow> = emptyList()
    private var query = ""
    private var multiSelect = false
    private val selected = linkedSetOf<Target>()

    private val adapter = Adapter(
        onPick = { target -> if (multiSelect) toggle(target) else sendTo(listOf(target)) },
        onFromContacts = { openContacts() },
        isSelected = { it in selected },
    )

    private val contactsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val ids = (result.data?.getLongArrayExtra(ForwardContactsActivity.EXTRA_RESULT)
            ?: LongArray(0)).toSet()
        // 从联系人勾的是角色：即使还没聊过也要能发（ForwardSender 会按需建会话）
        ids.forEach { id ->
            val name = singles.firstOrNull { it.companionId == id }?.companionName
                ?: companionsName(id)
            selected += Target.Single(id, name, null)
        }
        render()
        if (!multiSelect && selected.isNotEmpty()) sendTo(selected.toList())
    }

    private var allCompanions: List<com.rabbitc.aicompanion.core.data.db.CompanionEntity> = emptyList()

    private fun companionsName(id: Long): String =
        allCompanions.firstOrNull { it.id == id }?.name ?: "角色"

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityForwardPickBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)
        db = AppDatabase.get(this)

        binding.btnCancel.setOnClickListener { finish() }
        binding.btnMultiToggle.setOnClickListener {
            multiSelect = !multiSelect
            binding.btnMultiToggle.text = if (multiSelect) "取消多选" else "多选"
            binding.multiBar.isVisible = multiSelect
            if (!multiSelect) selected.clear()
            render()
        }
        binding.btnDone.setOnClickListener { sendTo(selected.toList()) }
        binding.searchInput.doAfterTextChanged {
            query = it?.toString()?.trim().orEmpty()
            render()
        }

        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                db.companionDao().observeAll().collect { allCompanions = it }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                db.conversationDao().observeChatList().collect { list ->
                    singles = list.filter { !it.hidden }
                    render()
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                db.conversationDao().observeGroupList().collect { list ->
                    groups = list.filter { !it.hidden }
                    render()
                }
            }
        }
    }

    /** 最近聊天：单聊 + 群聊混排，按更新时间倒序；「从联系人选择」固定第一行。 */
    private fun render() {
        val rows = mutableListOf<Row>()
        rows += Row.FromContacts
        val targets = buildTargets().filter { it.name.contains(query, ignoreCase = true) }
        targets.forEach { rows += Row.Target(it) }
        adapter.submitList(rows)
        binding.emptyHint.isVisible = targets.isEmpty()
        binding.multiInfo.text = "已选 ${selected.size} 项"
        binding.btnDone.text = "完成(${selected.size})"
        binding.btnDone.isEnabled = selected.isNotEmpty()
        binding.btnDone.alpha = if (selected.isNotEmpty()) 1f else 0.4f
        adapter.notifyDataSetChanged()
    }

    private fun buildTargets(): List<Target> =
        singles.map { Target.Single(it.companionId, it.companionName, it.avatarRef) } +
            groups.map { Target.Group(it.conversationId, it.title, it.avatarPath) }

    /** 打开「从联系人选择」：把已勾的角色带过去，回来合并。 */
    private fun openContacts() {
        val already = selected.filterIsInstance<Target.Single>().map { it.id }.toLongArray()
        contactsLauncher.launch(ForwardContactsActivity.intent(this, already))
    }

    private fun toggle(target: Target) {
        if (!selected.remove(target)) selected += target
        render()
    }

    /** 落库 + 返回：转发到群聊时会顺带起一轮编排，让群内其他 AI 立刻接话。 */
    private fun sendTo(targets: List<Target>) {
        if (targets.isEmpty()) {
            Toast.makeText(this, "先选几个聊天", Toast.LENGTH_SHORT).show()
            return
        }
        val content = intent.getStringExtra(EXTRA_CONTENT).orEmpty()
        if (ForwardSnapshot.decode(content) == null) {
            Toast.makeText(this, "转发内容已失效", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val resolved = targets.map { target ->
            when (target) {
                is Target.Single -> ForwardTarget.Single(target.id, target.name)
                is Target.Group -> ForwardTarget.Group(target.id, target.name)
            }
        }
        val selfName = UserPrefs.nickname(this).ifBlank { "我" }
        lifecycleScope.launch {
            val groupIds = ForwardSender.send(db, resolved, ForwardSnapshot.decode(content)!!, selfName)
            // 群聊：转发后让成员立即接一轮（用户要的效果）。转发记录已经落库，
            // GroupPromptAssembler 会把它还原成可读文本喂给模型，所以这里只开一轮、不新增人类消息。
            // 用应用级 scope：页面马上关闭，回合要在后台继续跑完。
            if (groupIds.isNotEmpty()) {
                FORWARD_SCOPE.launch {
                    val manager = (application as? com.rabbitc.aicompanion.CompanionApp)?.pluginManager
                    val engine = com.rabbitc.aicompanion.core.group.GroupEngines.create(db, pluginManager = manager)
                    groupIds.forEach { gid ->
                        runCatching {
                            engine.startRound(
                                com.rabbitc.aicompanion.core.group.GroupRun(gid, initialTurnIndex = 0),
                                emptyList(),
                            ).collect { /* 消息由 engine 内部落库；这里不展示，消费掉即可 */ }
                        }
                    }
                }
            }
            Toast.makeText(this@ForwardPickActivity, "已转发到 ${resolved.size} 个聊天", Toast.LENGTH_SHORT).show()
            setResult(Activity.RESULT_OK)
            finish()
        }
    }

    private sealed class Target {
        abstract val id: Long
        abstract val name: String
        data class Single(override val id: Long, override val name: String, val avatarRef: String?) : Target()
        data class Group(override val id: Long, override val name: String, val avatarPath: String) : Target()
    }

    private sealed class Row {
        object FromContacts : Row()
        data class Target(val target: ForwardPickActivity.Target) : Row()
    }

    private class Adapter(
        private val onPick: (Target) -> Unit,
        private val onFromContacts: () -> Unit,
        private val isSelected: (Target) -> Boolean,
    ) : ListAdapter<Row, RecyclerView.ViewHolder>(DIFF) {

        override fun getItemViewType(position: Int) = if (getItem(position) is Row.FromContacts) 1 else 2

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return Holder(ItemForwardContactBinding.inflate(inflater, parent, false))
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val h = holder as Holder
            when (val row = getItem(position)) {
                is Row.FromContacts -> h.bindContacts(onFromContacts)
                is Row.Target -> h.bind(row.target, onPick, isSelected)
            }
        }

        private class Holder(private val b: ItemForwardContactBinding) : RecyclerView.ViewHolder(b.root) {
            fun bindContacts(onClick: () -> Unit) {
                // 用用户真实头像（设了就显示，没设回落预设兔子）
                UserAvatarStore.bind(b.avatar, b.root.context)
                b.name.text = "从联系人选择"
                b.checkBox.isVisible = false
                b.checkTick.isVisible = false
                b.root.setOnClickListener { onClick() }
            }

            fun bind(
                target: Target,
                onPick: (Target) -> Unit,
                isSelected: (Target) -> Boolean,
            ) {
                when (target) {
                    is Target.Single -> AvatarLoader.bind(b.avatar, target.id, target.avatarRef)
                    is Target.Group -> {
                        val cached = ImageMessages.load(target.avatarPath, 100)
                        if (cached != null) b.avatar.setImageBitmap(cached)
                        else b.avatar.setImageResource(AvatarPresets.at(target.id.toInt()))
                    }
                }
                b.name.text = target.name
                val checked = isSelected(target)
                b.checkBox.isVisible = true
                b.checkBox.setBackgroundResource(
                    if (checked) R.drawable.bg_check_circle_on else R.drawable.bg_check_circle_off,
                )
                b.checkTick.isVisible = checked
                b.root.setOnClickListener { onPick(target) }
            }
        }

        companion object {
            val DIFF = object : DiffUtil.ItemCallback<Row>() {
                override fun areItemsTheSame(oldItem: Row, newItem: Row): Boolean =
                    when {
                        oldItem is Row.FromContacts && newItem is Row.FromContacts -> true
                        oldItem is Row.Target && newItem is Row.Target -> oldItem.target == newItem.target
                        else -> false
                    }
                override fun areContentsTheSame(oldItem: Row, newItem: Row) = oldItem == newItem
            }
        }
    }

    companion object {
        const val EXTRA_CONTENT = "forwardContent"

        /** 转发后的群聊回合在后台跑：页面会立刻关闭，不能挂在 lifecycleScope 上被取消。 */
        private val FORWARD_SCOPE = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun intent(context: Context, content: String): Intent =
            Intent(context, ForwardPickActivity::class.java).putExtra(EXTRA_CONTENT, content)
    }
}
