package com.rabbitc.aicompanion.ui.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.rabbitc.aicompanion.core.forward.ForwardSnapshot
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityForwardDetailBinding
import com.rabbitc.aicompanion.ui.MetroInsets

/**
 * 转发聊天记录详情页：只读气泡列表。
 *
 * 快照从 [EXTRA_CONTENT] 传进来（就是消息里存的那串 `[[FORWARD]]JSON`），页面不查库：
 * 这样即使源消息被删、源会话被清，已经转发出去的那份记录仍然看得见。
 */
class ForwardDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityForwardDetailBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityForwardDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        binding.btnBack.setOnClickListener { finish() }

        val snapshot = ForwardSnapshot.decode(intent.getStringExtra(EXTRA_CONTENT).orEmpty())
        if (snapshot == null) {
            finish()
            return
        }
        binding.title.text = snapshot.title
        binding.list.layoutManager = LinearLayoutManager(this)
        val adapter = ForwardDetailAdapter()
        binding.list.adapter = adapter
        adapter.submitList(snapshot.items)
    }

    companion object {
        const val EXTRA_CONTENT = "forwardContent"

        fun intent(context: Context, content: String): Intent =
            Intent(context, ForwardDetailActivity::class.java).putExtra(EXTRA_CONTENT, content)
    }
}
