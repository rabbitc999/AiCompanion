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
    /**
     * Section 类。
     */
    data class Section(val letter: String) : ContactRow()
    /**
     * Person 类。
     */
    data class Person(val companion: CompanionEntity) : ContactRow()
}

/**
 * 通讯录适配器：角色按拼音首字母分组，分组条夹在中间。
 */
class ContactsAdapter(
    private val onOpenPerson: (CompanionEntity) -> Unit,
) : ListAdapter<ContactRow, RecyclerView.ViewHolder>(DIFF) {

    /**
     * 返回指定位置的类型以区分条目布局。
     *
     * @param position 列表位置
     * @return Int 类型结果
     */
    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is ContactRow.Section -> TYPE_SECTION
        is ContactRow.Person -> TYPE_PERSON
    }

    /**
     * 创建列表项 ViewHolder 并加载条目布局。
     *
     * @param parent 父布局
     * @param viewType viewType
     * @return RecyclerView.ViewHolder 类型结果
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_SECTION -> SectionVH(ItemContactSectionBinding.inflate(inflater, parent, false))
            else -> RowVH(ItemContactRowBinding.inflate(inflater, parent, false))
        }
    }

    /**
     * 把数据绑定到指定位置的列表项。
     *
     * @param holder 视图持有者
     * @param position 列表位置
     */
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = getItem(position)
        when {
            holder is SectionVH && item is ContactRow.Section -> holder.bind(item)
            holder is RowVH && item is ContactRow.Person -> holder.bindPerson(item, onOpenPerson)
        }
    }

    /**
     * SectionVH 类。
     */
    private class SectionVH(private val b: ItemContactSectionBinding) : RecyclerView.ViewHolder(b.root) {
        /**
         * 把数据绑定到视图或控件。
         *
         * @param item 条目
         */
        fun bind(item: ContactRow.Section) {
            b.letter.text = item.letter
        }
    }

    /**
     * RowVH 类。
     */
    private class RowVH(private val b: ItemContactRowBinding) : RecyclerView.ViewHolder(b.root) {
        /**
         * 绑定联系人。
         *
         * @param item 条目
         * @param onClick onClick
         */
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
            /**
             * 判断两个条目是否为同一实体。
             * DiffUtil 用它决定移动还是刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             * @return Boolean 类型结果
             */
            override fun areItemsTheSame(oldItem: ContactRow, newItem: ContactRow): Boolean =
                when {
                    oldItem is ContactRow.Section && newItem is ContactRow.Section ->
                        oldItem.letter == newItem.letter
                    oldItem is ContactRow.Person && newItem is ContactRow.Person ->
                        oldItem.companion.id == newItem.companion.id
                    else -> false
                }

            /**
             * 判断同一实体的内容是否变化。
             * DiffUtil 用它决定是否触发局部刷新。
             *
             * @param oldItem oldItem
             * @param newItem newItem
             * @return Boolean 类型结果
             */
            override fun areContentsTheSame(oldItem: ContactRow, newItem: ContactRow): Boolean =
                oldItem == newItem
        }
    }
}
