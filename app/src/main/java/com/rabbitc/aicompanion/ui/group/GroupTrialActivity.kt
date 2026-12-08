package com.rabbitc.aicompanion.ui.group

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import com.google.android.material.materialswitch.MaterialSwitch
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.group.GroupEvent
import com.rabbitc.aicompanion.core.group.GroupTrialRunner
import com.rabbitc.aicompanion.databinding.ActivityGroupTrialBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.rabbitc.aicompanion.core.theme.ThemeStyle

/**
 * 群聊试跑页（**debug 专用**，入口在设置页且被 `BuildConfig.DEBUG` 包着）。
 *
 * 选 2～3 个角色 + 一句开场，一口气跑 20 轮，把每一句按「[名字] 内容」打到页面上和 logcat 里。
 * 验收标准只有一条：20 轮读下来不尴尬（AGENTS.md §11.11 M0）。
 */
class GroupTrialActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGroupTrialBinding
    private val runner by lazy { GroupTrialRunner(this) }
    private val picks = linkedMapOf<Long, MaterialSwitch>()
    private var job: Job? = null
    private var trial: GroupTrialRunner.Trial? = null
    private val lines = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        // 先套配色再 super.onCreate()：布局一 inflate，?attr/ 就定型了
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityGroupTrialBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnRun.setOnClickListener { startTrial() }
        binding.btnStop.setOnClickListener {
            job?.cancel()
            job = null
        }
        binding.btnExport.setOnClickListener { export() }

        lifecycleScope.launch {
            val companions = AppDatabase.get(this@GroupTrialActivity).companionDao().getAll()
            companions.forEach { c ->
                val box = MaterialSwitch(this@GroupTrialActivity).apply {
                    text = c.name
                    textSize = 14f
                    gravity = Gravity.CENTER_VERTICAL
                }
                box.setOnCheckedChangeListener { _, checked ->
                    if (checked) {
                        picks[c.id] = box
                        // 最多 3 个：再点就挤掉最早勾上的那个
                        if (picks.size > 3) {
                            val first = picks.keys.first()
                            picks.remove(first)?.isChecked = false
                        }
                    } else {
                        picks.remove(c.id)
                    }
                }
                binding.memberList.addView(
                    box,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            if (companions.size < 2) {
                binding.status.text = "至少要有两个角色才能试跑群聊"
            }
        }
    }

    private fun startTrial() {
        val ids = picks.filterValues { it.isChecked }.keys.toList()
        if (ids.size < 2) {
            Toast.makeText(this, "选 2～3 个角色", Toast.LENGTH_SHORT).show()
            return
        }
        val topic = binding.topicInput.text.toString().trim().ifBlank { "随便聊聊最近发生的事" }
        val rounds = binding.roundsSlider.value.toInt()
        job?.cancel()
        lines.setLength(0)
        binding.transcript.text = ""
        binding.status.text = "准备开始…"
        binding.btnStop.isVisible = true
        binding.btnExport.isVisible = false
        job = lifecycleScope.launch {
            val created = runner.create(ids, topic) ?: run {
                binding.status.text = "建群失败（角色不存在？）"
                return@launch
            }
            trial = created
            append("—— 群名：${created.title} / 话题：$topic ——")
            var produced = 0
            try {
                runner.run(created, opening = topic, rounds = rounds).collect { event ->
                    when (event) {
                        is GroupEvent.Thinking -> binding.status.text = "${event.senderName} 正在输入…"
                        is GroupEvent.Message -> {
                            if (event.message.role == "system") {
                                append("· ${event.message.content}")
                            } else {
                                produced++
                                append("[${event.message.senderName}] ${event.message.content}")
                            }
                        }
                        is GroupEvent.RoundEnd -> binding.status.text = "第 $produced / $rounds 条（${event.reason.label}）"
                        is GroupEvent.Failed -> append("！${event.message}")
                        else -> Unit
                    }
                }
                binding.status.text = "完成：共 $produced 条机器人发言"
            } catch (e: Exception) {
                binding.status.text = "中断：${e.message ?: e.javaClass.simpleName}"
            } finally {
                binding.btnStop.isVisible = false
                binding.btnExport.isVisible = produced > 0
            }
        }
    }

    @SuppressLint("SetTextI18n")
    private fun append(line: String) {
        lines.append(line).append('\n')
        binding.transcript.text = lines.toString()
        // logcat 里也打一份：adb logcat -s GroupTrial
        Log.i("GroupTrial", line)
    }

    private fun export() {
        val t = trial ?: return
        lifecycleScope.launch {
            val file = runner.export(t)
            append("（已导出到 ${file.absolutePath}）")
            Toast.makeText(this@GroupTrialActivity, "已导出：${file.absolutePath}", Toast.LENGTH_LONG).show()
            Log.i("GroupTrial", lines.toString())
        }
    }

    companion object {
        fun intent(context: Context) = Intent(context, GroupTrialActivity::class.java)
    }
}
