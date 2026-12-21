package com.rabbitc.aicompanion.ui.favorites

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.common.Paging
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.FavoriteEntity
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityFavoritesBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 收藏夹（消息页的「爱心文件夹」）。
 *
 * 存的是消息快照，消息删了也还看得到；分页逻辑和长期记忆页一致（每页 20 条，页码统一走
 * [Paging]），不因为收藏多了就一次画几百张卡片。点一条复制正文，右侧爱心用于移除。
 */
class FavoritesActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFavoritesBinding
    private lateinit var db: AppDatabase

    private val adapter = FavoritesAdapter(
        onCopy = { copy(it) },
        onRemove = { confirmRemove(it) },
        onLongPress = { showItemActions(it) },
    )

    private var all: List<FavoriteEntity> = emptyList()
    /** 叠加内容 / 时间筛选后的结果；分页只在这个列表上做。 */
    private var matched: List<FavoriteEntity> = emptyList()
    private var page = 0
    private var selectionMode = false
    private var query = ""
    private var timeFilter = FavoritesFilter.TIME_ALL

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

        binding = ActivityFavoritesBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        MetroInsets.padHead(binding.headBar)

        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        adapter.onSelectionChanged = { updateSelectionBar() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            /**
             * 处理系统返回键。
             * 在返回前先退出多选/输入等中间态，避免直接退出页面。
             */
            override fun handleOnBackPressed() {
                if (selectionMode) exitSelection() else finish()
            }
        })
        binding.btnManage.setOnClickListener {
            if (selectionMode) exitSelection() else enterSelection()
        }
        binding.btnSelectAll.setOnClickListener {
            adapter.selectAll(matched.map { it.id })
            updateSelectionBar()
        }
        binding.btnBatchDelete.setOnClickListener { confirmBatchDelete() }

        setupTimeChips()
        binding.favoriteSearch.doAfterTextChanged { editable ->
            query = editable?.toString().orEmpty()
            page = 0
            exitSelection()
            render()
        }

        binding.pagerBar.btnPrevPage.setOnClickListener {
            if (page > 0) {
                page--
                render()
                binding.list.scrollToPosition(0)
            }
        }
        binding.pagerBar.btnNextPage.setOnClickListener {
            if (page < Paging.pageCount(matched.size, PAGE_SIZE) - 1) {
                page++
                render()
                binding.list.scrollToPosition(0)
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                db.favoriteDao().observeAll().collect {
                    all = it
                    render()
                    updateSelectionBar()
                }
            }
        }
    }

    /** 时间窗口芯片：全部 / 今天 / 近 7 天 / 近 30 天，和内容搜索叠加。 */
    private fun setupTimeChips() {
        FavoritesFilter.TIME_LABELS.forEachIndexed { index, label ->
            val chip = layoutInflater.inflate(R.layout.chip_qq, binding.timeGroup, false) as Chip
            chip.id = View.generateViewId()
            chip.text = label
            chip.isChecked = index == timeFilter
            chip.setOnClickListener {
                timeFilter = index
                for (i in 0 until binding.timeGroup.childCount) {
                    (binding.timeGroup.getChildAt(i) as? Chip)?.isChecked =
                        binding.timeGroup.getChildAt(i) === chip
                }
                page = 0
                exitSelection()
                render()
            }
            binding.timeGroup.addView(chip)
        }
    }

    /**
     * 根据当前状态刷新界面。
     * 状态集中渲染，避免多处零散更新导致不一致。
     */
    private fun render() {
        matched = FavoritesFilter.apply(all, query, timeFilter)
        page = Paging.clampPage(page, matched.size, PAGE_SIZE)
        // 先裁掉已经不在当前筛选结果里的勾选，再提交新列表
        adapter.retainOnly(matched.map { it.id })
        adapter.submitList(Paging.slice(matched, page, PAGE_SIZE))
        binding.emptyHint.isVisible = matched.isEmpty()
        binding.emptyHint.text = if (all.isNotEmpty()) {
            "没有匹配的收藏，换个关键词或时间段试试。"
        } else {
            "还没有收藏。长按一条消息，点「收藏」试试。"
        }

        val pages = Paging.pageCount(matched.size, PAGE_SIZE)
        binding.pagerBar.root.isVisible = pages > 1
        if (pages > 1) {
            binding.pagerBar.pageInfo.text = Paging.label(page, matched.size, PAGE_SIZE)
            binding.pagerBar.btnPrevPage.isEnabled = page > 0
            binding.pagerBar.btnNextPage.isEnabled = page < pages - 1
            binding.pagerBar.btnPrevPage.alpha = if (page > 0) 1f else 0.4f
            binding.pagerBar.btnNextPage.alpha = if (page < pages - 1) 1f else 0.4f
        }
    }

    /** 长按一条收藏：复制 / 删除二选一，不再额外画勾选框。 */
    private fun showItemActions(item: FavoriteEntity) {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle(item.senderName.ifBlank { "收藏" })
            .setItems(arrayOf("复制", "删除")) { _, which ->
                when (which) {
                    0 -> copy(item)
                    1 -> confirmRemove(item)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 复制相关处理。
     *
     * @param item 条目
     */
    private fun copy(item: FavoriteEntity) {
        getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("favorite", item.content))
        Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
    }

    /**
     * 进入选中态。
     */
    private fun enterSelection() {
        selectionMode = true
        adapter.setSelectionMode(true)
        binding.btnManage.text = "完成"
        binding.selectionBar.isVisible = true
        updateSelectionBar()
    }

    /**
     * 退出选中态。
     */
    private fun exitSelection() {
        if (!selectionMode) return
        selectionMode = false
        adapter.setSelectionMode(false)
        binding.btnManage.text = "管理"
        binding.selectionBar.isVisible = false
    }

    /**
     * 更新选中态栏。
     */
    private fun updateSelectionBar() {
        if (!selectionMode) return
        val count = adapter.selectedIds().size
        binding.selectionInfo.text = "已选 $count 项"
        val enabled = count > 0
        binding.btnBatchDelete.isEnabled = enabled
        binding.btnBatchDelete.alpha = if (enabled) 1f else 0.4f
    }

    /** 批量删除只动收藏快照，聊天记录不受影响。 */
    private fun confirmBatchDelete() {
        val ids = adapter.selectedIds()
        if (ids.isEmpty()) {
            Toast.makeText(this, "先勾选收藏", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("删除所选收藏")
            .setMessage("将移除 ${ids.size} 条收藏，聊天记录不受影响。")
            .setPositiveButton("删除") { _, _ ->
                lifecycleScope.launch { db.favoriteDao().deleteByIds(ids) }
                exitSelection()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 确认Remove。
     *
     * @param item 条目
     */
    private fun confirmRemove(item: FavoriteEntity) {
        MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)
            .setTitle("从收藏里移除？")
            .setMessage("只会移除收藏夹里的这一条，聊天记录不受影响。")
            .setPositiveButton("移除") { _, _ ->
                lifecycleScope.launch { db.favoriteDao().delete(item.id) }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 页面或视图销毁时释放资源、解绑监听。
     * 防止监听器持有引用造成泄漏。
     */
    override fun onDestroy() {
        binding.list.adapter = null
        super.onDestroy()
    }

    companion object {
        private const val PAGE_SIZE = 20

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @return Intent 类型结果
         */
        fun intent(context: Context): Intent =
            Intent(context, FavoritesActivity::class.java)
    }
}
