package com.remmium

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable

class SearchSuggestions(private val context: Context, private val entries: List<LibraryEntry>) : BaseAdapter(), Filterable {
    private var matches = emptyList<LibraryEntry>()

    override fun getCount() = matches.size
    override fun getItem(position: Int) = matches[position]
    override fun getItemId(position: Int) = getItem(position).id

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val entry = getItem(position)
        val icon = when (entry.kind) {
            "bookmark" -> R.drawable.ic_bookmark
            "shortcut" -> R.drawable.ic_home
            "search" -> R.drawable.ic_search
            else -> R.drawable.ic_history
        }
        return Ui.row(context, entry.title.ifBlank { entry.url }, if (entry.kind == "search") "Recent search" else entry.url, icon, singleLine = true) {}.apply {
            isClickable = false
            isFocusable = false
        }
    }

    private val suggestionsFilter = object : Filter() {
        override fun performFiltering(constraint: CharSequence?): FilterResults {
            val query = constraint?.toString()?.trim().orEmpty()
            val results = if (query.isEmpty()) emptyList() else entries.asSequence()
                .filter { it.title.contains(query, true) || it.url.contains(query, true) }
                .sortedByDescending { it.title.startsWith(query, true) || it.url.substringAfter("://").startsWith(query, true) }
                .distinctBy { if (it.kind == "search") it.title else it.url }
                .take(12).toList()
            return FilterResults().apply { values = results; count = results.size }
        }

        override fun publishResults(constraint: CharSequence?, results: FilterResults) {
            matches = (results.values as? List<*>)?.filterIsInstance<LibraryEntry>().orEmpty()
            notifyDataSetChanged()
        }

        override fun convertResultToString(resultValue: Any?): CharSequence {
            val entry = resultValue as? LibraryEntry ?: return ""
            return if (entry.kind == "search") entry.title else entry.url
        }
    }

    override fun getFilter() = suggestionsFilter
}
