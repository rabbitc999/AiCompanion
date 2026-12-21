package com.rabbitc.aicompanion.ui.chat

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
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
import com.rabbitc.aicompanion.core.common.PinyinIndex
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityForwardContactsBinding
import com.rabbitc.aicompanion.databinding.ItemContactSectionBinding
import com.rabbitc.aicompanion.databinding.ItemForwardContactBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.avatar.AvatarLoader
import kotlinx.coroutines.launch

/**
 * 转发用「从联系人选择」页：只列角色，按原有通讯录的拼音 A-Z 分组。
 *
 * 不做「相关好友 / 标签分组」——那些是微信的关系标签，本应用的通讯录只有 A-Z 一套。
 * 支持多选：勾选后点「完成」回传角色 id 数组。
 */
class ForwardContactsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityForwardContactsBinding
    private lateinit var db: AppDatabase
    private var companions: List<CompanionEntity> = emptyList()
    private var query = ""
    private val selected = linkedSetOf<Long>()

    private val adapter = Adapter(
        onToggle = { id ->
            if (!selected.remove(id)) selected += id
        },
        isSelected = { it in selected },
    )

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
        binding = ActivityForwardContactsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)
        db = AppDatabase.get(this)

        intent.getLongArrayExtra(EXTRA_SELECTED)?.let { selected.addAll(it.toList()) }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnDone.setOnClickListener {
            if (selected.isEmpty()) {
                Toast.makeText(this, "先选几个角色", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_RESULT, selected.toLongArray()))
            finish()
        }
        binding.searchInput.doAfterTextChanged {
            query = it?.toString()?.trim().orEmpty()
            render()
        }

        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        binding.list.itemAnimator = null

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                db.companionDao().observeAll().collect { list ->
                    companions = list
                    render()
                }
            }
        }
    }

    /**
     * 根据当前状态刷新界面。
     * 状态集中渲染，避免多处零散更新导致不一致。
     */
    private fun render() {
        val sorted = companions
            .filter { query.isEmpty() || it.name.contains(query, ignoreCase = true) }
            .sortedWith(compareBy(PinyinIndex.comparator()) { it.name })
        val rows = mutableListOf<Row>()
        var section: String? = null
        sorted.forEach { c ->
            val letter = PinyinIndex.section(c.name)
            if (letter != section) {
                section = letter
                rows += Row.Section(letter)
            }
            rows += Row.Person(c)
        }
        adapter.submitList(rows)
        binding.emptyHint.isVisible = sorted.isEmpty()
        adapter.notifyDataSetChanged() // 勾选态变了要重画，submitList 同实例不会触发
    }

    /**
     * Row 类。
     */
    private sealed class Row {
        /**
         * Section 类。
         */
        data class Section(val letter: String) : Row()
        /**
         * Person 类。
         */
        data class Person(val companion: CompanionEntity) : Row()
    }

    /**
     * Adapter 类。
     */
    private class Adapter(
        private val onToggle: (Long) -> Unit,
        private val isSelected: (Long) -> Boolean,
    ) : ListAdapter<Row, RecyclerView.ViewHolder>(DIFF) {

        /**
         * 返回指定位置的类型以区分条目布局。
         *
         * @param position 列表位置
         * @return Int 类型结果
         */
        override fun getItemViewType(position: Int): Int =
            if (getItem(position) is Row.Section) 1 else 2

        /**
         * 创建列表项 ViewHolder 并加载条目布局。
         *
         * @param parent 父布局
         * @param viewType viewType
         * @return RecyclerView.ViewHolder 类型结果
         */
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == 1) {
                SectionVH(ItemContactSectionBinding.inflate(inflater, parent, false))
            } else {
                PersonVH(ItemForwardContactBinding.inflate(inflater, parent, false))
            }
        }

        /**
         * 把数据绑定到指定位置的列表项。
         *
         * @param holder 视图持有者
         * @param position 列表位置
         */
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = getItem(position)
            when {
                holder is SectionVH && row is Row.Section -> holder.b.letter.text = row.letter
                holder is PersonVH && row is Row.Person -> holder.bind(row.companion)
            }
        }

        /**
         * SectionVH 类。
         */
        private class SectionVH(val b: ItemContactSectionBinding) : RecyclerView.ViewHolder(b.root)

        /**
         * PersonVH 类。
         */
        private inner class PersonVH(private val b: ItemForwardContactBinding) : RecyclerView.ViewHolder(b.root) {
            /**
             * 把数据绑定到视图或控件。
             *
             * @param c c
             */
            fun bind(c: CompanionEntity) {
                AvatarLoader.bind(b.avatar, c.id, c.avatarUri)
                b.name.text = c.name
                val checked = isSelected(c.id)
                b.checkBox.setBackgroundResource(
                    if (checked) com.rabbitc.aicompanion.R.drawable.bg_check_circle_on
                    else com.rabbitc.aicompanion.R.drawable.bg_check_circle_off,
                )
                b.checkTick.isVisible = checked
                b.root.setOnClickListener { onToggle(c.id); notifyDataSetChanged() }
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
                        oldItem is Row.Section && newItem is Row.Section -> oldItem.letter == newItem.letter
                        oldItem is Row.Person && newItem is Row.Person -> oldItem.companion.id == newItem.companion.id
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
        const val EXTRA_SELECTED = "selected"
        const val EXTRA_RESULT = "result"

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param selected selected
         * @return Intent 类型结果
         */
        fun intent(context: Context, selected: LongArray = emptyArray<Long>().toLongArray()): Intent =
            Intent(context, ForwardContactsActivity::class.java).putExtra(EXTRA_SELECTED, selected)
    }
}
