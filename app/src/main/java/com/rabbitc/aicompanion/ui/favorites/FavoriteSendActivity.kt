package com.rabbitc.aicompanion.ui.favorites

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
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
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.FavoriteEntity
import com.rabbitc.aicompanion.core.favorite.FavoriteSend
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityFavoriteSendBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.launch

/**
 * 「发送收藏」选择页：聊天页底部工具条的收藏按钮进来。
 *
 * 挑一条收藏 → 回传收藏 id → 聊天页把它发进当前会话。
 * 这里只做选择，发送由聊天页完成。
 *
 * 与收藏夹页（[FavoritesActivity]）的区别：那页是管理（复制 / 删除 / 批量管理），
 * 这页是挑选发送，所以不带时间筛选芯片和分页，只留搜索。
 */
class FavoriteSendActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFavoriteSendBinding
    private lateinit var db: AppDatabase

    private val adapter = FavoriteSendAdapter(onPick = { toggle(it) })

    private var all: List<FavoriteEntity> = emptyList()
    private var query = ""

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

        binding = ActivityFavoriteSendBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        MetroInsets.padHead(binding.headBar)

        binding.btnBack.setOnClickListener { finish() }
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        binding.btnSend.setOnClickListener { sendSelected() }

        binding.searchInput.doAfterTextChanged { editable ->
            query = editable?.toString().orEmpty()
            render()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                db.favoriteDao().observeAll().collect {
                    all = it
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
        val matched = if (query.isBlank()) {
            all
        } else {
            all.filter {
                it.content.contains(query, ignoreCase = true) ||
                    it.senderName.contains(query, ignoreCase = true)
            }
        }
        adapter.retainOnly(matched.map { it.id })
        adapter.submitList(matched)
        binding.emptyHint.isVisible = matched.isEmpty()
        binding.emptyHint.text = if (all.isNotEmpty()) {
            "没有匹配的收藏，换个关键词试试。"
        } else {
            "还没有收藏。长按一条消息，点「收藏」试试。"
        }
        updateSendState()
    }

    /**
     * 切换相关处理。
     *
     * @param item 条目
     */
    private fun toggle(item: FavoriteEntity) {
        adapter.select(item.id)
        updateSendState()
    }

    /**
     * 更新发送状态。
     */
    private fun updateSendState() {
        val selected = all.firstOrNull { it.id == adapter.selectedId }
        val enabled = selected != null && FavoriteSend.body(selected.content).isNotEmpty()
        binding.btnSend.isEnabled = enabled
        binding.btnSend.alpha = if (enabled) 1f else 0.4f
        binding.selectionInfo.text = if (selected == null) {
            "选一条收藏发出去"
        } else {
            "${selected.senderName.ifBlank { "我" }}：${selected.content.take(20)}"
        }
    }

    /** 回传收藏 id：真正的发送在聊天页做。 */
    private fun sendSelected() {
        val selected = all.firstOrNull { it.id == adapter.selectedId }
        if (selected == null) {
            Toast.makeText(this, "先选一条收藏", Toast.LENGTH_SHORT).show()
            return
        }
        if (FavoriteSend.body(selected.content).isEmpty()) {
            Toast.makeText(this, "这条收藏没有可发送的内容", Toast.LENGTH_SHORT).show()
            return
        }
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_FAVORITE_ID, selected.id))
        finish()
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
        const val EXTRA_FAVORITE_ID = "favoriteId"

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @return Intent 类型结果
         */
        fun intent(context: Context): Intent =
            Intent(context, FavoriteSendActivity::class.java)
    }
}
