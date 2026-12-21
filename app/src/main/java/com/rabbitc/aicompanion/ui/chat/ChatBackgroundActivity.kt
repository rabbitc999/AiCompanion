package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.AppSettingsEntity
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityChatBackgroundBinding
import com.rabbitc.aicompanion.databinding.ItemChatBackgroundBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 聊天背景独立页。
 *
 * 从系统设置主页或聊天设置页「聊天背景」进来；配色样式页也能直接选预设。
 * 预设 + 自定义各占一行，点一下即时生效——
 * 和配色页一样的「选了就走」，不设置「保存」按钮：背景改完退回聊天页就能看到。
 * 所有会话共用同一份背景（[ChatBackgrounds.KEY]），换一次全部生效。
 */
class ChatBackgroundActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatBackgroundBinding
    private lateinit var db: AppDatabase

    private var current = 0

    private val picker = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { ChatBackgrounds.save(this@ChatBackgroundActivity, uri) }
            if (saved) {
                persist(ChatBackgrounds.CUSTOM_INDEX)
            } else {
                Toast.makeText(this@ChatBackgroundActivity, "这张图片读取失败，换一张试试", Toast.LENGTH_SHORT).show()
            }
        }
    }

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

        binding = ActivityChatBackgroundBinding.inflate(layoutInflater)
        setContentView(binding.root)
        db = AppDatabase.get(this)

        MetroInsets.padHead(binding.headBar)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }

        binding.headTitle.text = "聊天背景"
        binding.btnBack.setOnClickListener { finish() }

        load()
    }

    /**
     * 从数据源加载数据。
     */
    private fun load() {
        lifecycleScope.launch {
            current = withContext(Dispatchers.IO) {
                ChatBackgrounds.readIndex { key -> db.appSettingsDao().get(key)?.value }
            }
            render()
        }
    }

    /**
     * 根据当前状态刷新界面。
     * 状态集中渲染，避免多处零散更新导致不一致。
     */
    private fun render() {
        binding.bgList.removeAllViews()
        val labels = ChatBackgrounds.labels()
        labels.indices.forEach { index -> binding.bgList.addView(row(index, labels[index])) }
    }

    /**
     * 行相关处理。
     *
     * @param index 索引
     * @param label label
     */
    private fun row(index: Int, label: String) =
        ItemChatBackgroundBinding.inflate(layoutInflater, binding.bgList, false).also { row ->
            // 自定义项没有预设图可预览，直接给当前自定义图；没选过就留空底
            if (index == ChatBackgrounds.CUSTOM_INDEX) {
                ChatBackgrounds.load(this)?.let { row.preview.setImageBitmap(it) }
                    ?: row.preview.setImageResource(R.color.qq_page_bg)
            } else {
                ChatBackgrounds.applyTo(this, row.preview, index)
            }
            row.label.text = label
            row.check.isVisible = index == current
            row.root.setOnClickListener { choose(index) }
        }.root

    /** 选中即落库并刷新选中勾；相册项先拉图，选完才落库。 */
    private fun choose(index: Int) {
        if (index == ChatBackgrounds.CUSTOM_INDEX) {
            picker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        } else {
            persist(index)
        }
    }

    /**
     * 把数据写入持久层。
     *
     * @param index 索引
     */
    private fun persist(index: Int) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                db.appSettingsDao().put(
                    AppSettingsEntity(ChatBackgrounds.KEY, index.toString()),
                )
            }
            current = index
            render()
        }
    }

    companion object {
        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @return Intent 类型结果
         */
        fun intent(context: Context): Intent =
            Intent(context, ChatBackgroundActivity::class.java)
    }
}
