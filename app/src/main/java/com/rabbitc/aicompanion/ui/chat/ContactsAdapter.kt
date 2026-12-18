package com.rabbitc.aicompanion.ui.chat

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.databinding.ItemContactRowBinding
import com.rabbitc.aicompanion.databinding.ItemContactSectionBinding
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader

/** 通讯录的一行：字母分组条，或一个角色。 */
sealed class ContactRow {
    data class Section(val letter: String) : ContactRow()
    data class Person(val companion: CompanionEntity) : ContactRow()
}

/**
 * 通讯录适配器：角色按拼音首字母分组，分组条夹在中间。
 */
class ContactsAdapter(
    private val onOpenPerson: (CompanionEntity) -> Unit,
) : ListAdapter<ContactRow, RecyclerView.ViewHolder>(DIFF) {

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is ContactRow.Section -> TYPE_SECTION
        is ContactRow.Person -> TYPE_PERSON
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_SECTION -> SectionVH(ItemContactSectionBinding.inflate(inflater, parent, false))
            else -> RowVH(ItemContactRowBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = getItem(position)
        when {
            holder is SectionVH && item is ContactRow.Section -> holder.bind(item)
            holder is RowVH && item is ContactRow.Person -> holder.bindPerson(item, onOpenPerson)
        }
    }

    private class SectionVH(private val b: ItemContactSectionBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: ContactRow.Section) {
            b.letter.text = item.letter
        }
    }

    private class RowVH(private val b: ItemContactRowBinding) : RecyclerView.ViewHolder(b.root) {
        fun bindPerson(item: ContactRow.Person, onClick: (CompanionEntity) -> Unit) {
            val c = item.companion
            b.name.text = c.name
            AvatarLoader.bind(b.avatar, c.id, c.avatarUri)
            b.root.setOnClickListener { onClick(c) }
        }
    }

    companion object {
        private const val TYPE_SECTION = 2
        private const val TYPE_PERSON = 3

        private val DIFF = object : DiffUtil.ItemCallback<ContactRow>() {
            override fun areItemsTheSame(oldItem: ContactRow, newItem: ContactRow): Boolean =
                when {
                    oldItem is ContactRow.Section && newItem is ContactRow.Section ->
                        oldItem.letter == newItem.letter
                    oldItem is ContactRow.Person && newItem is ContactRow.Person ->
                        oldItem.companion.id == newItem.companion.id
                    else -> false
                }

            override fun areContentsTheSame(oldItem: ContactRow, newItem: ContactRow): Boolean =
                oldItem == newItem
        }
    }
}
