package com.rabbitc.aicompanion.ui.local

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.aicompanion.R
import com.rabbitc.aicompanion.core.local.humanSize
import com.rabbitc.aicompanion.databinding.ItemLocalModelBinding

/** 本机模型列表。按钮文案完全由 [LocalModelViewModel.State] 推出来，UI 不自己记状态。 */
class LocalModelAdapter(
    private val onAction: (LocalModelViewModel.Row) -> Unit,
    private val onDelete: (LocalModelViewModel.Row) -> Unit,
) : ListAdapter<LocalModelViewModel.Row, LocalModelAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemLocalModelBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    /**
     * 进度更新走「局部绑定」。
     *
     * 下载时每 200ms 就来一条新状态。如果整卡重绑，RecyclerView 默认的 ItemAnimator 会
     * 把它当成「内容变了」做一次淡出淡入——肉眼看就是卡片一直在闪。只有进度类字段变化时
     * 只改进度条和两行文案，其余视图一概不碰。
     */
    override fun onBindViewHolder(holder: VH, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) holder.bind(getItem(position)) else holder.bindProgress(getItem(position))
    }

    inner class VH(private val b: ItemLocalModelBinding) : RecyclerView.ViewHolder(b.root) {

        /** 只刷新进度条、状态文案、按钮文案——不动布局、不重建视图。 */
        fun bindProgress(row: LocalModelViewModel.Row) {
            val busy = isBusy(row.state)
            if (busy && b.progress.isVisible) b.progress.progress = percent(row)
            b.status.text = statusText(row)
            b.btnAction.text = actionText(row)
            b.speedNote.isVisible = busy
        }

        fun bind(row: LocalModelViewModel.Row) {
            val ctx = b.root.context
            b.name.text = row.spec.displayName
            b.meta.text = "${humanSize(row.spec.sizeBytes)} · ${row.spec.note}"

            b.status.text = statusText(row)
            val color = when (row.state) {
                LocalModelViewModel.State.ERROR -> R.color.qq_danger
                LocalModelViewModel.State.READY -> R.color.qq_success
                else -> R.color.qq_muted
            }
            b.status.setTextColor(ctx.getColor(color))

            val busy = isBusy(row.state)
            b.progress.isVisible = busy
            if (busy) b.progress.progress = percent(row)
            b.speedNote.isVisible = busy

            b.btnAction.text = actionText(row)
            b.btnAction.setOnClickListener { onAction(row) }

            b.btnDelete.isVisible = row.state != LocalModelViewModel.State.IDLE || row.bytes > 0
            b.btnDelete.setOnClickListener { onDelete(row) }
        }

        private fun percent(row: LocalModelViewModel.Row): Int = (row.fraction * 1000).toInt()

        private fun statusText(row: LocalModelViewModel.Row): String =
            if (row.state == LocalModelViewModel.State.DOWNLOADING && row.speedBps > 0) {
                "${row.message} · ${humanSize(row.speedBps)}/s"
            } else {
                row.message
            }

        private fun actionText(row: LocalModelViewModel.Row): String = when (row.state) {
            LocalModelViewModel.State.DOWNLOADING -> "暂停"
            LocalModelViewModel.State.VERIFYING -> "取消"
            LocalModelViewModel.State.READY -> "重新下载"
            LocalModelViewModel.State.ERROR -> "重试"
            LocalModelViewModel.State.IDLE -> if (row.bytes > 0) "继续下载" else "下载"
        }
    }

    private companion object {
        const val PAYLOAD_PROGRESS = "progress"

        fun isBusy(state: LocalModelViewModel.State): Boolean =
            state == LocalModelViewModel.State.DOWNLOADING || state == LocalModelViewModel.State.VERIFYING

        val DIFF = object : DiffUtil.ItemCallback<LocalModelViewModel.Row>() {
            override fun areItemsTheSame(a: LocalModelViewModel.Row, b: LocalModelViewModel.Row) =
                a.spec.id == b.spec.id

            override fun areContentsTheSame(a: LocalModelViewModel.Row, b: LocalModelViewModel.Row) = a == b

            override fun getChangePayload(
                a: LocalModelViewModel.Row,
                b: LocalModelViewModel.Row,
            ): Any = PAYLOAD_PROGRESS
        }
    }
}
