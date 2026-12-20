package com.local.majchartimporter.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.local.majchartimporter.R
import com.local.majchartimporter.core.ChartImportOutcomeStatus
import com.local.majchartimporter.core.ImportHistoryItem
import com.local.majchartimporter.databinding.ItemHistoryBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryAdapter : RecyclerView.Adapter<HistoryAdapter.VH>() {
    private var items: List<ImportHistoryItem> = emptyList()
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())

    fun submitList(newItems: List<ImportHistoryItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemHistoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val ctx = holder.binding.root.context
        holder.binding.historyTitle.text = "${item.versionFolder} / ${item.titleFolder}"
        holder.binding.historyPath.text = item.targetPath

        val (statusText, statusColorRes) = when (item.status) {
            ChartImportOutcomeStatus.IMPORTED -> "已导入" to R.color.status_ok
            ChartImportOutcomeStatus.OVERWRITTEN -> "已覆盖" to R.color.status_ok
            ChartImportOutcomeStatus.RENAMED -> "已保留两份" to R.color.status_ok
            ChartImportOutcomeStatus.SKIPPED -> "已跳过" to R.color.status_warn
            ChartImportOutcomeStatus.FAILED -> "失败" to R.color.status_err
        }
        holder.binding.historyStatus.text = statusText
        holder.binding.historyStatus.setTextColor(ContextCompat.getColor(ctx, statusColorRes))

        val timeText = if (item.timestampMs > 0L) timeFormat.format(Date(item.timestampMs)) else ""
        val extra = item.message?.let { " · $it" }.orEmpty()
        holder.binding.historyMeta.text = "$timeText · ${item.archiveName}$extra"
    }

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemHistoryBinding) : RecyclerView.ViewHolder(binding.root)
}
