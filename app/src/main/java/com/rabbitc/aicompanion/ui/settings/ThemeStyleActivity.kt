package com.rabbitc.aicompanion.ui.settings

import android.content.res.ColorStateList
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityThemeStyleBinding
import com.rabbitc.aicompanion.databinding.ItemThemeStyleBinding
import com.rabbitc.aicompanion.ui.MetroInsets

/**
 * 配色样式页：一行一套配色，点一下即时生效。
 *
 * 只有这一页是「选了就走」而不是「选了再点保存」——因为切换的结果要整页重进才能看到，
 * 给个「保存」按钮反而多一步。用户点完直接落在新配色的设置页上，这就是最好的预览。
 *
 * 五行用 LinearLayout 直接塞，不引 RecyclerView：五条固定项，滚动范围一屏内，
 * 加个 Adapter 只是多写 60 行样板。
 */
class ThemeStyleActivity : AppCompatActivity() {

    private lateinit var binding: ActivityThemeStyleBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        // 必须先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了。
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)

        binding = ActivityThemeStyleBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        binding.btnBack.setOnClickListener { finish() }
        render()
    }

    private fun render() {
        binding.styleList.removeAllViews()
        val current = ThemeStyle.current(this)
        ThemeStyle.all().forEach { palette ->
            binding.styleList.addView(row(palette, palette == current))
        }
    }

    private fun row(palette: ThemeStyle.Palette, selected: Boolean) =
        ItemThemeStyleBinding.inflate(layoutInflater, binding.styleList, false).also { row ->
            row.dotAccent.backgroundTintList = tint(palette.swatchAccent)
            row.dotSoft.backgroundTintList = tint(palette.swatchSoft)
            row.dotBubble.backgroundTintList = tint(palette.swatchBubble)
            row.label.text = palette.label
            row.tagline.text = palette.tagline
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
