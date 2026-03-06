package com.gemini.sibling.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.gemini.sibling.R
import java.io.File

data class FileNode(
    val file: File,
    val depth: Int,
    var isExpanded: Boolean,
    val isDirectory: Boolean
)

class FileTreeAdapter(
    private var rootFile: File?,
    private val onFileClick: (File) -> Unit
) : RecyclerView.Adapter<FileTreeAdapter.FileViewHolder>() {

    private val nodes = mutableListOf<FileNode>()

    init {
        reload()
    }

    fun updateRoot(newRoot: File) {
        rootFile = newRoot
        reload()
    }

    fun reload() {
        nodes.clear()
        rootFile?.let { root ->
            // Initial load only top level
            val children = root.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name })) ?: emptyList()
            children.forEach { file ->
                nodes.add(FileNode(file, 0, false, file.isDirectory))
            }
        }
        notifyDataSetChanged()
    }

    private fun toggleNode(position: Int) {
        val node = nodes[position]
        if (!node.isDirectory) return

        if (node.isExpanded) {
            // Collapse: Remove all descendants
            var count = 0
            val nextIndex = position + 1
            while (nextIndex < nodes.size && nodes[nextIndex].depth > node.depth) {
                nodes.removeAt(nextIndex)
                count++
            }
            node.isExpanded = false
            notifyItemRangeRemoved(nextIndex, count)
            notifyItemChanged(position)
        } else {
            // Expand: Add immediate children
            val children = node.file.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name })) ?: emptyList()
            var insertIndex = position + 1
            children.forEach { file ->
                nodes.add(insertIndex++, FileNode(file, node.depth + 1, false, file.isDirectory))
            }
            node.isExpanded = true
            notifyItemRangeInserted(position + 1, children.size)
            notifyItemChanged(position)
        }
    }

    class FileViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.fileName)
        val icon: ImageView = view.findViewById(R.id.fileIcon)
        val indent: View = view.findViewById(R.id.fileIndent)
        val arrow: ImageView = view.findViewById(R.id.fileArrow) // We need to add this to layout
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FileViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_file_tree, parent, false)
        return FileViewHolder(view)
    }

    override fun onBindViewHolder(holder: FileViewHolder, position: Int) {
        val node = nodes[position]
        holder.name.text = node.file.name
        holder.icon.setImageResource(if (node.isDirectory) R.drawable.ic_folder_blue else R.drawable.ic_code_file)
        
        // Indentation
        val indentSize = (node.depth * 16).toInt()
        val params = holder.indent.layoutParams
        params.width = (indentSize * holder.itemView.context.resources.displayMetrics.density).toInt()
        holder.indent.layoutParams = params
        
        // Arrow (only for directories)
        if (node.isDirectory) {
            holder.arrow.visibility = View.VISIBLE
            holder.arrow.rotation = if (node.isExpanded) 90f else 0f
        } else {
            holder.arrow.visibility = View.INVISIBLE
        }
        
        holder.itemView.setOnClickListener {
            if (node.isDirectory) {
                toggleNode(holder.adapterPosition)
            } else {
                onFileClick(node.file)
            }
        }
    }

    override fun getItemCount() = nodes.size
}
