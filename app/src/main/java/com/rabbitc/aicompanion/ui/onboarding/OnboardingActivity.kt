package com.rabbitc.aicompanion.ui.onboarding

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.getBool
import com.rabbitc.aicompanion.core.data.db.setBool
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityOnboardingBinding
import com.rabbitc.aicompanion.databinding.ItemOnboardingBinding
import com.rabbitc.aicompanion.ui.chat.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 首次使用引导页。
 *
 * 它本身是启动入口：冷启动先查 [KEY_SEEN]（写进 app_settings 数据库），看过了就直接进首页，
 * 没看过才显示三页引导。点「开始使用」或「跳过」时把标记写回数据库，之后永不重复。
 *
 * 用数据库而不是 SharedPreferences 存标记：跟应用其它开关一致，跟着备份走；用户清数据后
 * 会重新出现引导，这也符合「首次使用」的语义。
 */
class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private var currentPage = 0
    private var snapHelper: PagerSnapHelper? = null

    private val pages = listOf(
        Page(R.string.onboard_title_1, R.string.onboard_sub_1, R.drawable.ic_onboard_chat),
        Page(R.string.onboard_title_2, R.string.onboard_sub_2, R.drawable.ic_onboard_memory),
        Page(R.string.onboard_title_3, R.string.onboard_sub_3, R.drawable.ic_onboard_plugin),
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

        lifecycleScope.launch {
            val seen = withContext(Dispatchers.IO) {
                AppDatabase.get(applicationContext).appSettingsDao().getBool(KEY_SEEN, false)
            }
            if (seen) enterHome() else setupUi()
        }
    }

    /**
     * 初始化页面的视图与交互。
     */
    private fun setupUi() {
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        // 浅主色页面配深色状态栏图标
        WindowCompat.getInsetsController(window, window.decorView)
            ?.isAppearanceLightStatusBars = true

        binding.pager.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.pager.adapter = PageAdapter(pages)
        binding.pager.isNestedScrollingEnabled = false

        snapHelper = PagerSnapHelper().also { it.attachToRecyclerView(binding.pager) }

        repeat(pages.size) { binding.dots.addView(makeDot()) }
        updateDots(0)

        binding.pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            /**
             * 滚动状态变化时回调。
             *
             * @param rv rv
             * @param newState 新的滚动状态
             */
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return
                val view = snapHelper?.findSnapView(rv.layoutManager) ?: return
                val pos = rv.getChildAdapterPosition(view)
                if (pos in pages.indices) {
                    currentPage = pos
                    updateDots(pos)
                }
            }
        })

        binding.btnSkip.setOnClickListener { markSeenAndEnterHome() }
        binding.btnNext.setOnClickListener {
            if (currentPage < pages.lastIndex) {
                binding.pager.smoothScrollToPosition(currentPage + 1)
            } else {
                markSeenAndEnterHome()
            }
        }
    }

    /** 更新圆点高亮与底部按钮文案（最后一页变「开始使用」）。 */
    private fun updateDots(active: Int) {
        for (i in pages.indices) {
            val dot = binding.dots.getChildAt(i)
            val lp = dot.layoutParams as LinearLayout.LayoutParams
            lp.width = dp(if (i == active) 22 else 8)
            lp.height = dp(8)
            lp.setMargins(if (i == 0) 0 else dp(6), 0, 0, 0)
            dot.layoutParams = lp
            dot.background = dotShape(i == active)
        }
        binding.btnNext.setText(
            if (active == pages.lastIndex) R.string.onboard_start else R.string.onboard_next,
        )
    }

    /**
     * 生成Dot。
     * @return View 类型结果
     */
    private fun makeDot(): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(8), dp(8))
    }

    /**
     * dotShape相关处理。
     *
     * @param active active
     * @return GradientDrawable 类型结果
     */
    private fun dotShape(active: Boolean): GradientDrawable {
        val accent = ThemeStyle.color(this, R.attr.mcAccent)
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (active) accent else Color.parseColor("#D8D8D8"))
        }
    }

    /**
     * dp 转 px。
     * 布局代码里需按屏幕密度换算。
     *
     * @param value 值
     * @return Int 类型结果
     */
    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics,
        ).toInt()

    /** 标记已看过并进首页：标记写入数据库后才跳转，保证下次冷启动一定跳过。 */
    private fun markSeenAndEnterHome() {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                AppDatabase.get(applicationContext).appSettingsDao().setBool(KEY_SEEN, true)
            }
            enterHome()
        }
    }

    /**
     * 进入Home。
     */
    private fun enterHome() {
        startActivity(Intent(this, MainActivity::class.java))
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        finish()
    }

    /**
     * Page 类。
     */
    private data class Page(val titleRes: Int, val subtitleRes: Int, val artRes: Int)

    /**
     * PageAdapter 类。
     */
    private class PageAdapter(private val pages: List<Page>) : RecyclerView.Adapter<PageViewHolder>() {
        /**
         * 创建列表项 ViewHolder 并加载条目布局。
         *
         * @param parent 父布局
         * @param viewType viewType
         * @return PageViewHolder 类型结果
         */
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
            val item = ItemOnboardingBinding.inflate(
                LayoutInflater.from(parent.context), parent, false,
            )
            item.root.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            )
            return PageViewHolder(item)
        }

        /**
         * 把数据绑定到指定位置的列表项。
         *
         * @param holder 视图持有者
         * @param position 列表位置
         */
        override fun onBindViewHolder(holder: PageViewHolder, position: Int) = holder.bind(pages[position])

        /**
         * 返回列表项总数。
         * @return Int 类型结果
         */
        override fun getItemCount(): Int = pages.size
    }

    /**
     * PageViewHolder 类。
     */
    private class PageViewHolder(private val item: ItemOnboardingBinding) : RecyclerView.ViewHolder(item.root) {
        /**
         * 把数据绑定到视图或控件。
         *
         * @param page page
         */
        fun bind(page: Page) {
            item.title.setText(page.titleRes)
            item.subtitle.setText(page.subtitleRes)
            item.illustration.setImageResource(page.artRes)
        }
    }

    companion object {
        private const val KEY_SEEN = "onboarding_seen_v1"
    }
}
