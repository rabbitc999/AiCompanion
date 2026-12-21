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
import com.rabbitc.aicompanion.core.forward.ForwardSender
import com.rabbitc.aicompanion.core.forward.ForwardSnapshot
import com.rabbitc.aicompanion.core.forward.ForwardTarget
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.user.UserPrefs
import com.rabbitc.aicompanion.databinding.ActivityForwardPickBinding
import com.rabbitc.aicompanion.databinding.ItemForwardContactBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import com.rabbitc.aicompanion.ui.avatar.UserAvatarStore
import kotlinx.coroutines.launch

/**
 * 转发的「选择聊天」页：列出最近单聊，支持单选和多选。
 *
 * - 单选：点一行立刻发送并返回（对应微信「选择聊天 → 点一下就转发」）；
 * - 多选：右上角切「多选」，勾选后点「完成(N)」一次发到多个角色；
 * - 「从联系人选择」走 [ForwardContactsActivity]，按通讯录 A-Z 分组，不显示最近转发。
 *
 * 落库在这里完成：收到的是转发快照 content（消息里存的那串），选中目标后
 * [ForwardSender.send] 写一条转发消息；转发不主动触发 AI 回复。
 */
class ForwardPickActivity : AppCompatActivity() {

    private lateinit var binding: ActivityForwardPickBinding
    private lateinit var db: AppDatabase
    private var singles: List<ChatListRow> = emptyList()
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
            selected += Target(id, name, null)
        }
        render()
        if (!multiSelect && selected.isNotEmpty()) sendTo(selected.toList())
    }

    private var allCompanions: List<com.rabbitc.aicompanion.core.data.db.CompanionEntity> = emptyList()

    /**
     * companions名称相关处理。
     *
     * @param id 标识
     * @return String 类型结果
     */
    private fun companionsName(id: Long): String =
        allCompanions.firstOrNull { it.id == id }?.name ?: "角色"

    /**
     * 初始化页面：设置主题、加载布局、绑定视图与监听器。
     * 主题必须在 inflate 前套用，否则 ?attr/ 颜色会定型错误。
     *
     * @param savedInstanceState 保存的实例状态
     */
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
    }

    /** 最近单聊按更新时间倒序；「从联系人选择」固定第一行。 */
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

    /**
     * 构建Targets。
     * @return List<Target> 类型结果
     */
    private fun buildTargets(): List<Target> =
        singles.map { Target(it.companionId, it.companionName, it.avatarRef) }

    /** 打开「从联系人选择」：把已勾的角色带过去，回来合并。 */
    private fun openContacts() {
        val already = selected.map { it.id }.toLongArray()
        contactsLauncher.launch(ForwardContactsActivity.intent(this, already))
    }

    /**
     * 切换相关处理。
     *
     * @param target 目标
     */
    private fun toggle(target: Target) {
        if (!selected.remove(target)) selected += target
        render()
    }

    /** 落库 + 返回。 */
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
        val resolved = targets.map { ForwardTarget(it.id, it.name) }
        val selfName = UserPrefs.nickname(this).ifBlank { "我" }
        lifecycleScope.launch {
            ForwardSender.send(db, resolved, ForwardSnapshot.decode(content)!!, selfName)
            Toast.makeText(this@ForwardPickActivity, "已转发到 ${resolved.size} 个角色", Toast.LENGTH_SHORT).show()
            setResult(Activity.RESULT_OK)
            finish()
        }
    }

    /**
     * Target 类。
     */
    private data class Target(val id: Long, val name: String, val avatarRef: String?)

    /**
     * Row 类。
     */
    private sealed class Row {
        /**
         * FromContacts 单例对象。
         */
        object FromContacts : Row()
        /**
         * Target 类。
         */
        data class Target(val target: ForwardPickActivity.Target) : Row()
    }

    /**
     * Adapter 类。
     */
    private class Adapter(
        private val onPick: (Target) -> Unit,
        private val onFromContacts: () -> Unit,
        private val isSelected: (Target) -> Boolean,
    ) : ListAdapter<Row, RecyclerView.ViewHolder>(DIFF) {

        /**
         * 返回指定位置的类型以区分条目布局。
         *
         * @param position 列表位置
         */
        override fun getItemViewType(position: Int) = if (getItem(position) is Row.FromContacts) 1 else 2

        /**
         * 创建列表项 ViewHolder 并加载条目布局。
         *
         * @param parent 父布局
         * @param viewType viewType
         * @return RecyclerView.ViewHolder 类型结果
         */
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return Holder(ItemForwardContactBinding.inflate(inflater, parent, false))
        }

        /**
         * 把数据绑定到指定位置的列表项。
         *
         * @param holder 视图持有者
         * @param position 列表位置
         */
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val h = holder as Holder
            when (val row = getItem(position)) {
                is Row.FromContacts -> h.bindContacts(onFromContacts)
                is Row.Target -> h.bind(row.target, onPick, isSelected)
            }
        }

        /**
         * Holder 类。
         */
        private class Holder(private val b: ItemForwardContactBinding) : RecyclerView.ViewHolder(b.root) {
            /**
             * 绑定联系人。
             *
             * @param onClick onClick
             */
            fun bindContacts(onClick: () -> Unit) {
                // 用用户真实头像（设了就显示，没设回落预设兔子）
                UserAvatarStore.bind(b.avatar, b.root.context)
                b.name.text = "从联系人选择"
                b.checkBox.isVisible = false
                b.checkTick.isVisible = false
                b.root.setOnClickListener { onClick() }
            }

            /**
             * 把数据绑定到视图或控件。
             *
             * @param target 目标
             * @param onPick on选择
             * @param isSelected is选中项
             */
            fun bind(
                target: Target,
                onPick: (Target) -> Unit,
                isSelected: (Target) -> Boolean,
            ) {
                AvatarLoader.bind(b.avatar, target.id, target.avatarRef)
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
                /**
                 * 判断两个条目是否为同一实体。
                 * DiffUtil 用它决定移动还是刷新。
                 *
                 * @param oldItem oldItem
                 * @param newItem newItem
                 * @return Boolean 类型结果
                 */
                override fun areItemsTheSame(oldItem: Row, newItem: Row): Boolean =
                    when {
                        oldItem is Row.FromContacts && newItem is Row.FromContacts -> true
                        oldItem is Row.Target && newItem is Row.Target -> oldItem.target == newItem.target
                        else -> false
                    }
                /**
                 * 判断同一实体的内容是否变化。
                 * DiffUtil 用它决定是否触发局部刷新。
                 *
                 * @param oldItem oldItem
                 * @param newItem newItem
                 */
                override fun areContentsTheSame(oldItem: Row, newItem: Row) = oldItem == newItem
            }
        }
    }

    companion object {
        const val EXTRA_CONTENT = "forwardContent"

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param content content
         * @return Intent 类型结果
         */
        fun intent(context: Context, content: String): Intent =
            Intent(context, ForwardPickActivity::class.java).putExtra(EXTRA_CONTENT, content)
    }
}
