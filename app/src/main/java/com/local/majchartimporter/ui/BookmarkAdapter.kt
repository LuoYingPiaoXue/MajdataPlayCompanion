package com.local.majchartimporter.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.local.majchartimporter.core.BookmarkItem
import com.local.majchartimporter.databinding.ItemBookmarkBinding

class BookmarkAdapter(
    private val onOpen: (BookmarkItem) -> Unit,
    private val onManage: (BookmarkItem) -> Unit
) : RecyclerView.Adapter<BookmarkAdapter.VH>() {

    private var items: List<BookmarkItem> = emptyList()

    fun submitList(newItems: List<BookmarkItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemBookmarkBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.binding.bookmarkTitle.text = item.title
        holder.binding.bookmarkUrl.text = item.url
        holder.binding.root.setOnClickListener { onOpen(item) }
        holder.binding.btnBookmarkMore.setOnClickListener { onManage(item) }
    }

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemBookmarkBinding) : RecyclerView.ViewHolder(binding.root)
}
