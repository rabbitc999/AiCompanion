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
import com.rabbitc.aicompanion.ui.favorites.FavoritesActivity
import com.rabbitc.aicompanion.ui.settings.SettingsActivity

/**
 * 四个根页面的底部导航：信息 / 角色 / 收藏信息 / 设置。
 *
 * 每个 tab 都是独立 Activity，不是「一个 Activity + 多 Screen」：
 * 点击直接 [Activity.startActivity] 目标页，再 finish 当前页，切页无动画（overridePendingTransition(0,0)），
 * 返回栈里始终只有一个根页，页面层级不随切换变深。这样从任何 tab 点系统返回都是退出应用，
 * 不会出现「在设置里返回又回到消息列表」的绕路。
 */
object BottomNav {

    /** 当前高亮哪一个 tab。 */
    enum class Tab { MESSAGES, CONTACTS, FAVORITES, SETTINGS }

    /** [view] 是 include 进来的 view_bottom_nav 根布局。 */
    fun bind(activity: Activity, view: View, current: Tab) {
        val b = ViewBottomNavBinding.bind(view)
        val active = ThemeStyle.color(activity, R.attr.mcAccentDeep)
        val inactive = ContextCompat.getColor(activity, R.color.qq_muted)

        val rows = listOf(
            b.navMessages to Tab.MESSAGES,
            b.navContacts to Tab.CONTACTS,
            b.navFavorites to Tab.FAVORITES,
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

    private fun switch(activity: Activity, target: Class<out Activity>) {
        if (activity::class.java == target) return
        activity.startActivity(Intent(activity, target))
        activity.overridePendingTransition(0, 0)
        activity.finish()
    }

    private fun iconId(tab: Tab): Int = when (tab) {
        Tab.MESSAGES -> R.id.navMessagesIcon
        Tab.CONTACTS -> R.id.navContactsIcon
        Tab.FAVORITES -> R.id.navFavoritesIcon
        Tab.SETTINGS -> R.id.navSettingsIcon
    }

    private fun labelId(tab: Tab): Int = when (tab) {
        Tab.MESSAGES -> R.id.navMessagesLabel
        Tab.CONTACTS -> R.id.navContactsLabel
        Tab.FAVORITES -> R.id.navFavoritesLabel
        Tab.SETTINGS -> R.id.navSettingsLabel
    }

    private fun targetOf(tab: Tab): Class<out Activity> = when (tab) {
        Tab.MESSAGES -> MainActivity::class.java
        Tab.CONTACTS -> ContactsActivity::class.java
        Tab.FAVORITES -> FavoritesActivity::class.java
        Tab.SETTINGS -> SettingsActivity::class.java
    }
}
