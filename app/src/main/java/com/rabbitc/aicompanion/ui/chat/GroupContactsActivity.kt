package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.GroupListRow
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityGroupContactsBinding
import com.rabbitc.aicompanion.databinding.ItemContactRowBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarPresets
import kotlinx.coroutines.launch

/**
 * 通讯录的「群聊」分组：微信里群聊是通讯录里一个单独的入口，点进来才看到全部群，
 * 不跟角色一起按 A-Z 排。点一行直接进群聊页。
 */
class GroupContactsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGroupContactsBinding
    private lateinit var db: AppDatabase

    private val adapter = GroupAdapter(onOpen = { startActivity(ChatActivity.intentGroup(this, it.conversationId)) })

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityGroupContactsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)
        MetroInsets.padHead(binding.headBar)
        binding.btnBack.setOnClickListener { finish() }

        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        binding.list.itemAnimator = null

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                db.conversationDao().observeGroupList().collect { groups ->
                    adapter.submitList(groups)
                    binding.emptyHint.isVisible = groups.isEmpty()
                }
            }
        }
    }

    private class GroupAdapter(private val onOpen: (GroupListRow) -> Unit) :
        ListAdapter<GroupListRow, GroupVH>(DIFF) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GroupVH =
            GroupVH(ItemContactRowBinding.inflate(LayoutInflater.from(parent.context), parent, false), onOpen)

        override fun onBindViewHolder(holder: GroupVH, position: Int) = holder.bind(getItem(position))

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<GroupListRow>() {
                override fun areItemsTheSame(old: GroupListRow, new: GroupListRow): Boolean =
                    old.conversationId == new.conversationId

                override fun areContentsTheSame(old: GroupListRow, new: GroupListRow): Boolean = old == new
            }
        }
    }

    private class GroupVH(
        private val b: ItemContactRowBinding,
        private val onOpen: (GroupListRow) -> Unit,
    ) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: GroupListRow) {
            b.avatar.isVisible = true
            b.groupIcon.isVisible = false
            val cached = ImageMessages.load(row.avatarPath, 100)
            if (cached != null) {
                b.avatar.setImageBitmap(cached)
            } else {
                b.avatar.setImageResource(AvatarPresets.at(row.conversationId.toInt()))
            }
            b.name.text = row.title
            b.subCount.text = "${row.memberCount + 1} 人"
            b.root.setOnClickListener { onOpen(row) }
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, GroupContactsActivity::class.java)
    }
}
