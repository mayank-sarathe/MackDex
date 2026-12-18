package io.github.mackdex.drawer

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import io.github.mackdex.R
import io.github.mackdex.utils.IconPackUtils

/** Shows the drawer's folders as tiles with a preview of the first four apps inside. */
class FolderAdapter(
    private val context: Context,
    private val groups: List<FolderGroup>,
    private val iconPackUtils: IconPackUtils?,
    private val onOpen: (AppFolder) -> Unit
) : RecyclerView.Adapter<FolderAdapter.ViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(LayoutInflater.from(context).inflate(R.layout.folder_entry, parent, false))

    override fun getItemCount() = groups.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val group = groups[position]
        holder.name.text = context.getString(group.folder.titleRes)
        holder.count.text = group.apps.size.toString()
        holder.previews.forEachIndexed { index, preview ->
            val app = group.apps.getOrNull(index)
            preview.setImageDrawable(
                when {
                    app == null -> null
                    iconPackUtils != null -> iconPackUtils.getAppThemedIcon(app.packageName)
                    else -> app.icon
                }
            )
        }
        holder.itemView.setOnClickListener { onOpen(group.folder) }
    }

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val name: TextView = itemView.findViewById(R.id.folder_name_tv)
        val count: TextView = itemView.findViewById(R.id.folder_count_tv)
        val previews: List<ImageView> = listOf(
            itemView.findViewById(R.id.folder_preview_1),
            itemView.findViewById(R.id.folder_preview_2),
            itemView.findViewById(R.id.folder_preview_3),
            itemView.findViewById(R.id.folder_preview_4)
        )
    }
}
