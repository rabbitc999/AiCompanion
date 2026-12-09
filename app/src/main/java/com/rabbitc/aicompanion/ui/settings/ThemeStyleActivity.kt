package com.rabbitc.aicompanion.ui.settings

import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.AppSettingsEntity
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityThemeStyleBinding
import com.rabbitc.aicompanion.databinding.ItemChatBackgroundBinding
import com.rabbitc.aicompanion.databinding.ItemThemeStyleBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import com.rabbitc.aicompanion.ui.chat.ChatBackgrounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 配色样式页：一行一套配色，点一下即时生效。
 *
 * 只有这一页是「选了就走」而不是「选了再点保存」——因为切换的结果要整页重进才能看到，
 * 给个「保存」按钮反而多一步。用户点完直接落在新配色的设置页上，这就是最好的预览。
 *
 * 两张卡：主题配色、聊天背景。固定项都用 LinearLayout 直接塞，不引 RecyclerView：
 * 加个 Adapter 只是多写 60 行样板。两件事各自分组，互不抢视觉。
 */
class ThemeStyleActivity : AppCompatActivity() {

    private lateinit var binding: ActivityThemeStyleBinding
    private lateinit var db: AppDatabase

    /** 当前背景下标，和 [ChatBackgrounds] 的下标约定一致。 */
    private var currentBg = 0

    /** 自定义背景走系统相册，和独立背景页共用同一套保存逻辑。 */
    private val bgPicker = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { ChatBackgrounds.save(this@ThemeStyleActivity, uri) }
            if (saved) {
                persistBackground(ChatBackgrounds.CUSTOM_INDEX)
            } else {
                Toast.makeText(this@ThemeStyleActivity, "这张图片读取失败，换一张试试", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 必须先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了。
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)

        binding = ActivityThemeStyleBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)
        db = AppDatabase.get(this)

        binding.btnBack.setOnClickListener { finish() }
        render()
        loadBackground()
    }

    private fun loadBackground() {
        lifecycleScope.launch {
            currentBg = withContext(Dispatchers.IO) {
                ChatBackgrounds.readIndex { key -> db.appSettingsDao().get(key)?.value }
            }
            renderBackgrounds()
        }
    }

    /** 背景选项复用独立页的行布局，但去掉里面的小卡片底，融进配色页这张卡。 */
    private fun renderBackgrounds() {
        binding.bgList.removeAllViews()
        ChatBackgrounds.labels().forEachIndexed { index, label ->
            if (index > 0) {
                binding.bgList.addView(
                    android.view.View(this).apply { setBackgroundResource(R.color.qq_line) },
                    android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 1,
                    ).apply { leftMargin = (30 * resources.displayMetrics.density).toInt() },
                )
            }
            binding.bgList.addView(backgroundRow(index, label))
        }
    }

    private fun backgroundRow(index: Int, label: String) =
        ItemChatBackgroundBinding.inflate(layoutInflater, binding.bgList, false).also { row ->
            row.root.background = null
            if (index == ChatBackgrounds.CUSTOM_INDEX) {
                ChatBackgrounds.load(this)?.let { row.preview.setImageBitmap(it) }
                    ?: row.preview.setImageResource(R.color.qq_page_bg)
            } else {
                ChatBackgrounds.applyTo(this, row.preview, index)
            }
            row.label.text = label
            row.check.isVisible = index == currentBg
            row.root.setOnClickListener { chooseBackground(index) }
        }.root

    private fun chooseBackground(index: Int) {
        if (index == ChatBackgrounds.CUSTOM_INDEX) {
            bgPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        } else {
            persistBackground(index)
        }
    }

    private fun persistBackground(index: Int) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                db.appSettingsDao().put(
                    AppSettingsEntity(ChatBackgrounds.KEY, index.toString()),
                )
            }
            currentBg = index
            renderBackgrounds()
        }
    }

    private fun render() {
        binding.styleList.removeAllViews()
        val current = ThemeStyle.current(this)
        ThemeStyle.all().forEachIndexed { index, palette ->
            if (index > 0) {
                binding.styleList.addView(
                    android.view.View(this).apply { setBackgroundResource(R.color.qq_line) },
                    android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 1,
                    ).apply { leftMargin = (30 * resources.displayMetrics.density).toInt() },
                )
            }
            binding.styleList.addView(row(palette, palette == current))
        }
    }

    private fun row(palette: ThemeStyle.Palette, selected: Boolean) =
        ItemThemeStyleBinding.inflate(layoutInflater, binding.styleList, false).also { row ->
            row.dotAccent.backgroundTintList = tint(palette.swatchAccent)
            row.dotSoft.backgroundTintList = tint(palette.swatchSoft)
            row.dotBubble.backgroundTintList = tint(palette.swatchBubble)
            row.label.text = palette.label
            row.check.isVisible = selected
            row.styleRow.setOnClickListener { choose(palette) }
        }.root

    private fun tint(colorRes: Int) =
        ColorStateList.valueOf(ContextCompat.getColor(this, colorRes))

    private fun choose(palette: ThemeStyle.Palette) {
        if (palette == ThemeStyle.current(this)) return
        ThemeStyle.save(this, palette)
        // 清栈重进消息页：否则会「这一页变粉了、退回首页还是蓝的」。
        // 入口就在首页标题栏，所以回首页正好是用户来的地方。
        ThemeStyle.restartHome(this)
        finish()
    }
}
