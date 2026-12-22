package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.PopupWindow
import androidx.activity.result.contract.ActivityResultContracts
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
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.common.PinyinIndex
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityContactsBinding
import com.rabbitc.aicompanion.databinding.PopupAddMenuBinding
import com.rabbitc.aicompanion.core.companion.SampleCompanions
import com.rabbitc.aicompanion.ui.BottomNav
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.companion.CompanionDuplicateActivity
import com.rabbitc.aicompanion.ui.companion.CompanionEditActivity
import kotlinx.coroutines.launch

/**
 * 通讯录（底部导航的「角色」tab）：微信通讯录那种结构。
 *
 * - 角色按名字拼音首字母分 A-Z / # 段；
 * - 和消息页 / 设置同为根页面，切页走 [BottomNav]，不是「一个 Activity + 多 Screen」。
 */
class ContactsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityContactsBinding
    private lateinit var db: AppDatabase

    private var companions: List<CompanionEntity> = emptyList()
    private var query = ""

    private val adapter = ContactsAdapter(
        onOpenPerson = { startActivity(ChatActivity.intent(this, it.id)) },
    )

    /** 选角色 JSON 文件后进复制页（导入模式）确认名字 / 关系 / 是否带记忆。 */
    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) startActivity(CompanionDuplicateActivity.intentImport(this, uri))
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

        // 1. 提前 inflate 布局
        binding = ActivityContactsBinding.inflate(layoutInflater)

        // 2. 必须在 setContentView 之前开启沉浸式，并设置窗口底色，防止底部闪白
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawableResource(R.color.qq_card)

        // 3. 处理系统栏 padding (必须在 setContentView 之前绑定 Listener)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }

        // 4. 最后设置 View
        setContentView(binding.root)

        // 初始化其他数据
        db = AppDatabase.get(this)
        MetroInsets.padHead(binding.headBar)

        BottomNav.bind(this, binding.bottomNav.root, BottomNav.Tab.CONTACTS)

        binding.btnAdd.setOnClickListener { showAddMenu() }
        binding.searchInput.doAfterTextChanged {
            query = it?.toString()?.trim().orEmpty()
            render()
        }

        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        binding.list.itemAnimator = null

        // 监听数据变化
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                db.companionDao().observeAll().collect { list ->
                    companions = list
                    render()
                }
            }
        }
    }

    /** 角色按拼音分组，搜索只过滤角色。 */
    private fun render() {
        val rows = mutableListOf<ContactRow>()
        val sorted = companions
            .filter { query.isEmpty() || it.name.contains(query, ignoreCase = true) }
            .sortedWith(compareBy(PinyinIndex.comparator()) { it.name })

        var currentSection: String? = null
        sorted.forEach { c ->
            val section = PinyinIndex.section(c.name)
            if (section != currentSection) {
                currentSection = section
                rows += ContactRow.Section(section)
            }
            rows += ContactRow.Person(c)
        }
        adapter.submitList(rows)
        binding.emptyHint.isVisible = sorted.isEmpty() && query.isNotEmpty()
    }

    /** 右上角「＋」：和消息页同一套气泡菜单（新建角色 / 添加示例 / 导入角色）。 */
    private fun showAddMenu() {
        val content = PopupAddMenuBinding.inflate(layoutInflater)
        val widthPx = resources.getDimensionPixelSize(R.dimen.popup_menu_width)
        val popup = android.widget.PopupWindow(
            content.root, widthPx, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, true,
        ).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            elevation = 8 * resources.displayMetrics.density
            isOutsideTouchable = true
            inputMethodMode = android.widget.PopupWindow.INPUT_METHOD_NOT_NEEDED
        }
        content.rowNewCompanion.setOnClickListener {
            popup.dismiss()
            startActivity(CompanionEditActivity.intent(this, 0L))
        }
        content.rowAddSamples.setOnClickListener {
            popup.dismiss()
            lifecycleScope.launch { SampleCompanions.addAll(db.companionDao()) }
        }
        content.rowImportCompanion.setOnClickListener {
            popup.dismiss()
            importPicker.launch(arrayOf("*/*"))
        }
        val xoff = binding.btnAdd.width - widthPx
        popup.showAsDropDown(binding.btnAdd, xoff, (2 * resources.displayMetrics.density).toInt())
    }

    companion object {
        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @return Intent 类型结果
         */
        fun intent(context: Context): Intent = Intent(context, ContactsActivity::class.java)
    }
}
