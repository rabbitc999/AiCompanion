package com.rabbitc.aicompanion.ui.about

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.rabbitc.aicompanion.BuildConfig
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.about.AboutStory
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.core.update.UpdateChecker
import com.rabbitc.aicompanion.databinding.ActivityAboutBinding
import com.rabbitc.aicompanion.ui.MetroInsets

/**
 * 关于与更新页：版本检查 / 作者 / 相关链接 / 作者的故事 / 使用声明。
 *
 * 原独立的「更新」页合并到这里，设置页只留一个「关于」入口。
 * 独立 Activity 而不是弹窗：这一页里有一篇两千多字的文章，塞进 AlertDialog 里读不下去，
 * 而且它和设置页是「同一层级的说明」，不是一次需要确认的操作。
 *
 * 「自动更新」开关控制每个应用进程是否静默检查并提醒新版本；本页不设手动检查入口。
 */
class AboutActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAboutBinding

    /** 故事只读一次：这一页出现时就会用到摘要与字数，提前读好免得来回碰 IO。 */
    private val storyBlocks by lazy {
        runCatching {
            assets.open("about/story.md").bufferedReader().use { it.readText() }
        }.map { AboutStory.parse(it) }.getOrNull()
    }

    /**
     * 初始化关于页：先套主题再 inflate，绑定导航、作者信息、外链与故事摘要。
     * @param savedInstanceState Activity 重建时保存的状态，本页不消费
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 导航栏区域用页面底色填充，内容在上方
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        MetroInsets.padHead(binding.headBar)

        binding.btnBack.setOnClickListener { finish() }
        binding.aboutAuthor.text = AUTHOR
        binding.aboutVersion.text = "v${BuildConfig.VERSION_NAME}"

        binding.rowGithub.setOnClickListener { openUrl(REPO_URL) }
        binding.rowBilibili.setOnClickListener { openBilibiliSpace() }

        bindUpdate()
        bindStory()
    }

    /**
     * 更新开关：打开时每个进程检查一次新版本并弹窗（去 GitHub 下载 / 跳过此版本 / 关闭），
     * 关闭则不检查；页面不另设手动检查按钮。
     */
    private fun bindUpdate() {
        binding.updateAutoSwitch.isChecked = UpdateChecker.isEnabled(this)
        binding.updateAutoSwitch.setOnCheckedChangeListener { _, checked ->
            UpdateChecker.setEnabled(this, checked)
        }
    }

    /**
     * 「作者的故事」卡片：摘要取开头两段，字数与节数当场数出来，
     * 不写死在布局里（以后改文章，卡片上的数字自己会跟着变）。
     */
    private fun bindStory() {
        val blocks = storyBlocks
        if (blocks.isNullOrEmpty()) {
            binding.aboutStoryLead.text = "故事还没写。"
            // 文件缺失时按钮不许点：点进去只会是一张空白页
            binding.btnReadStory.isEnabled = false
            return
        }

        binding.aboutStoryLead.text = AboutStory.preview(blocks)
        binding.btnReadStory.setOnClickListener {
            startActivity(Intent(this, AboutStoryActivity::class.java))
        }
    }

    /**
     * 用系统浏览器打开外部链接；没有应用能处理时给出 Toast 提示，避免点击无反应。
     * @param url 要打开的 http(s) 链接
     */
    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (error: Exception) {
            Toast.makeText(this, "无法打开链接", Toast.LENGTH_SHORT).show()
        }
    }

    /** 优先拉起 B 站客户端，没装时回退网页。 */
    private fun openBilibiliSpace() {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("bilibili://space/$BILI_UID"))
                    .setPackage("tv.danmaku.bili")
            )
        } catch (error: Exception) {
            openUrl("https://space.bilibili.com/$BILI_UID")
        }
    }

    companion object {
        /**
         * 设置页那一行「关于与更新」的跳转入口，统一在此构造以免各处散落 Intent 拼装。
         * @param context 启动来源上下文
         * @return 打开关于页的 Intent
         */
        fun intent(context: Context): Intent = Intent(context, AboutActivity::class.java)

        private const val AUTHOR = "小兔糖糖_OvO"
        private const val REPO_URL = "https://github.com/rabbitc999/AiCompanion"
        private const val BILI_UID = "291318539"
    }
}
