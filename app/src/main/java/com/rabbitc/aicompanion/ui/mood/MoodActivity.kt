package com.rabbitc.aicompanion.ui.mood

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.MoodEventEntity
import com.rabbitc.aicompanion.core.mood.MoodBadge
import com.rabbitc.aicompanion.core.mood.MoodGrade
import com.rabbitc.aicompanion.core.mood.MoodCurve
import com.rabbitc.aicompanion.core.mood.MoodDynamics
import com.rabbitc.aicompanion.core.mood.MoodProfile
import com.rabbitc.aicompanion.core.mood.MoodState
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityMoodBinding
import com.rabbitc.aicompanion.ui.MetroInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 心情页：某个角色此刻的心情档位 + 各项当前数值 + 24 小时曲线。
 *
 * 和关系页的分工（用户 2026-12-12 定）：关系与好感度页**不再放心情**，
 * 心情全部收进这一页，入口在聊天设置的心情卡。
 *
 * 这里如实显示小数——关系页那条「不给小数」是给曲线看的，
 * 用户明确要求这一页「显示心情的各种当前数值」，别把数字藏掉。
 */
class MoodActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMoodBinding
    private val db by lazy { AppDatabase.get(applicationContext) }
    private var companionId: Long = 0

    /**
     * ScreenData 类。
     */
    private data class ScreenData(
        val name: String,
        val avatarUri: String,
        val events: List<MoodEventEntity>,
        val personalityJson: String,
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
        binding = ActivityMoodBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        companionId = intent.getLongExtra(EXTRA_COMPANION_ID, 0L)
        if (companionId <= 0L) {
            android.widget.Toast.makeText(this, "没有指定角色", android.widget.Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        binding.btnBack.setOnClickListener { finish() }
        binding.headBar.setOnClickListener { finish() }
        binding.title.isClickable = false
        load()
    }

    /**
     * 页面重新回到前台时刷新数据或状态。
     * 回到前台时数据可能已被其他页面改动，需重新读取。
     */
    override fun onResume() {
        super.onResume()
        load()
    }

    /**
     * 从数据源加载数据。
     */
    private fun load() {
        lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                val c = db.companionDao().getById(companionId)
                ScreenData(
                    name = c?.name ?: "",
                    avatarUri = c?.avatarUri ?: "",
                    events = db.moodEventDao().getByCompanion(companionId),
                    personalityJson = c?.personalityJson ?: "{}",
                )
            }
            binding.title.text = "${data.name}的心情"
            render(data)
        }
    }

    /**
     * 根据当前状态刷新界面。
     * 状态集中渲染，避免多处零散更新导致不一致。
     *
     * @param data data
     */
    private fun render(data: ScreenData) {
        val now = System.currentTimeMillis()
        val profile = MoodProfile.from(data.personalityJson)
        // 没有事件时 MoodDynamics.at 会回落到角色基线（默认约「平」），
        // 所以这里始终有一个真实 state，UI 不需要再为 null 分支单独画一套。
        val state: MoodState = MoodDynamics.at(data.events, profile, now)
        val badge = MoodBadge.of(state)

        binding.moodFace.setGrade(badge.grade)
        binding.moodBadge.text = "此刻心情：${badge.label}"

        binding.valueV.text = fmt(state.v)
        binding.valueA.text = fmt(state.a)
        binding.valueTension.text = fmt(state.tension)
        binding.valueIntensity.text = fmt(state.intensity)
        binding.valueV.setTextColor(gradeColor(badge.grade))

        val curve = MoodCurve.from(data.events, profile, now)
        binding.moodCurve.setData(curve)
        binding.moodCurve.isVisible = !curve.isEmpty
        binding.moodCurveEmpty.isVisible = curve.isEmpty
    }

    /**
     * grade颜色相关处理。
     *
     * @param grade grade
     * @return Int 类型结果
     */
    private fun gradeColor(grade: MoodGrade): Int = when (grade) {
        MoodGrade.BAD -> getColor(R.color.qq_danger)
        MoodGrade.GOOD, MoodGrade.CALM -> ThemeStyle.color(this, R.attr.mcAccentDeep)
    }

    /**
     * fmt相关处理。
     *
     * @param v v
     * @return String 类型结果
     */
    private fun fmt(v: Double): String = String.format(Locale.getDefault(), "%.2f", v)

    companion object {
        private const val EXTRA_COMPANION_ID = "companion_id"

        /**
         * 构造启动本页的 Intent。
         * 统一入口，避免各处散落 Intent 拼装。
         *
         * @param context 上下文
         * @param companionId 角色标识
         * @return Intent 类型结果
         */
        fun intent(context: Context, companionId: Long): Intent =
            Intent(context, MoodActivity::class.java).putExtra(EXTRA_COMPANION_ID, companionId)
    }
}
