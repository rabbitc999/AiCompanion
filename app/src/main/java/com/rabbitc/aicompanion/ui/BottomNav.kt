package com.rabbitc.aicompanion.ui

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ViewBottomNavBinding
import com.rabbitc.aicompanion.ui.chat.ContactsActivity
import com.rabbitc.aicompanion.ui.chat.MainActivity
import com.rabbitc.aicompanion.ui.settings.SettingsActivity

/**
 * 三个根页面的底部导航：信息 / 联系人 / 设置。
 *
 * 收藏信息已挪到消息页标题栏「＋」旁，是二级页，不在这里占 tab。
 *
 * 每个 tab 都是独立 Activity，不是「一个 Activity + 多 Screen」：
 * 点击直接 [Activity.startActivity] 目标页，再 finish 当前页，切页无动画（overridePendingTransition(0,0)），
 * 返回栈里始终只有一个根页，页面层级不随切换变深。这样从任何 tab 点系统返回都是退出应用，
 * 不会出现「在设置里返回又回到消息列表」的绕路。
 */
object BottomNav {

    /** 当前高亮哪一个 tab。 */
    enum class Tab { MESSAGES, CONTACTS, SETTINGS }

    /**
     * 把底部导航视图绑定到当前根页：高亮 [current] 对应 tab，其余 tab 注册点击跳转。
     *
     * 选中色取主题强调色 [R.attr.mcAccentDeep]，未选中用固定灰阶 —— 灰阶不参与换色，
     * 这样切换主题时高亮一目了然，也符合「危险色/灰阶/白卡不参与换色」的配色规则。
     * 点击已在当前页的 tab 不动作（[switch] 内也会再判一次），避免无意义的重建。
     *
     * @param activity 承载导航的根 Activity，用于取色与启动目标页
     * @param view include 进来的 view_bottom_nav 根布局
     * @param current 当前高亮的 tab
     */
    fun bind(activity: Activity, view: View, current: Tab) {
        val b = ViewBottomNavBinding.bind(view)
        val active = ThemeStyle.color(activity, R.attr.mcAccentDeep)
        val inactive = ContextCompat.getColor(activity, R.color.qq_muted)

        val rows = listOf(
            b.navMessages to Tab.MESSAGES,
            b.navContacts to Tab.CONTACTS,
            b.navSettings to Tab.SETTINGS,
        )
        rows.forEach { (row, tab) ->
            val selected = tab == current
            val color = ColorStateList.valueOf(if (selected) active else inactive)
            row.findViewById<ImageView>(iconId(tab)).imageTintList = color
            row.findViewById<TextView>(labelId(tab)).setTextColor(color)
            row.setOnClickListener {
                if (!selected) switch(activity, targetOf(tab))
            }
        }
    }

    /**
     * 切到目标根页：先启动再以零动画结束当前页，保证返回栈里始终只有一个根页。
     *
     * 无动画是刻意的 —— 三个 tab 平级，切页应像换标签而非页面跳转，避免视觉上的层级感。
     * 若目标就是当前页则直接返回，防止重复启动自身。
     *
     * @param activity 当前根 Activity
     * @param target 要切换到的目标根 Activity 类型
     */
    private fun switch(activity: Activity, target: Class<out Activity>) {
        if (activity::class.java == target) return
        activity.startActivity(Intent(activity, target))
        activity.overridePendingTransition(0, 0)
        activity.finish()
    }

    /**
     * 把 tab 映射到其图标 ImageView 的资源 id。
     * @param tab 目标 tab
     * @return 该 tab 图标控件在 view_bottom_nav 中的 id
     */
    private fun iconId(tab: Tab): Int = when (tab) {
        Tab.MESSAGES -> R.id.navMessagesIcon
        Tab.CONTACTS -> R.id.navContactsIcon
        Tab.SETTINGS -> R.id.navSettingsIcon
    }

    /**
     * 把 tab 映射到其文字 TextView 的资源 id。
     * @param tab 目标 tab
     * @return 该 tab 文字控件在 view_bottom_nav 中的 id
     */
    private fun labelId(tab: Tab): Int = when (tab) {
        Tab.MESSAGES -> R.id.navMessagesLabel
        Tab.CONTACTS -> R.id.navContactsLabel
        Tab.SETTINGS -> R.id.navSettingsLabel
    }

    /**
     * 把 tab 映射到对应的根 Activity 类型，供 [switch] 启动。
     * 三个 tab 分别对应信息 / 联系人 / 设置三个平级根页。
     * @param tab 目标 tab
     * @return 该 tab 对应的根 Activity 的 Class
     */
    private fun targetOf(tab: Tab): Class<out Activity> = when (tab) {
        Tab.MESSAGES -> MainActivity::class.java
        Tab.CONTACTS -> ContactsActivity::class.java
        Tab.SETTINGS -> SettingsActivity::class.java
    }
}
