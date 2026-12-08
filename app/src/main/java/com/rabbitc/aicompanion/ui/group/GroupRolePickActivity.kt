package com.rabbitc.aicompanion.ui.group

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.rabbitc.aicompanion.core.theme.ThemeStyle
import com.rabbitc.aicompanion.databinding.ActivityGroupRolePickBinding
import com.rabbitc.aicompanion.databinding.ItemRoleOptionBinding
import com.rabbitc.aicompanion.ui.MetroInsets

/**
 * 群成员「作用」独立选择页：建群 / 群设置共用。
 *
 * 原来是 MaterialAlertDialog 的单选弹框，长说明挤在窄弹框里要折三行、还压住成员列表；
 * 现在按全应用「长内容独立 Activity」的口径改成一页：标题带角色名、四个选项铺满卡片，
 * 点一项即回传选中的 role 并关闭，返回键 = 取消（不带结果）。
 */
class GroupRolePickActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGroupRolePickBinding

    private val companionName: String by lazy { intent.getStringExtra(EXTRA_NAME).orEmpty() }
    private val currentRole: String by lazy { intent.getStringExtra(EXTRA_ROLE).orEmpty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        binding = ActivityGroupRolePickBinding.inflate(layoutInflater)
        setContentView(binding.root)
        MetroInsets.padHead(binding.headBar)

        binding.headTitle.text = if (companionName.isBlank()) {
            "在群里的作用"
        } else {
            "$companionName 在群里的作用"
        }
        binding.btnBack.setOnClickListener { finish() }
        renderOptions()
    }

    private fun renderOptions() {
        binding.roleList.removeAllViews()
        GroupRoleOptions.all.forEach { role ->
            val row = ItemRoleOptionBinding.inflate(layoutInflater, binding.roleList, false)
            val selected = role == currentRole
            row.radioSwitch.isChecked = selected
            row.optionText.text = GroupRoleOptions.fullLabel(role)
            row.root.setOnClickListener {
                setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT_ROLE, role))
                finish()
            }
            binding.roleList.addView(row.root)
        }
    }

    companion object {
        private const val EXTRA_NAME = "companion_name"
        private const val EXTRA_ROLE = "current_role"
        private const val EXTRA_RESULT_ROLE = "result_role"

        fun intent(context: Context, companionName: String, currentRole: String): Intent =
            Intent(context, GroupRolePickActivity::class.java)
                .putExtra(EXTRA_NAME, companionName)
                .putExtra(EXTRA_ROLE, currentRole)

        /** 只认 RESULT_OK 的回传；取消时返回 null。 */
        fun pickedRole(resultCode: Int, data: Intent?): String? =
            if (resultCode == Activity.RESULT_OK) data?.getStringExtra(EXTRA_RESULT_ROLE) else null
    }
}
