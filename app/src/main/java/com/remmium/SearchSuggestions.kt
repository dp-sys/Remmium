package com.remmium

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.AutoCompleteTextView
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import java.util.Locale

class SearchSuggestions(
    private val field: AutoCompleteTextView,
    private val entries: List<LibraryEntry>,
    private val foreground: () -> Boolean,
    private val googleEnabled: () -> Boolean
) : BaseAdapter(), Filterable {
    private val handler = Handler(Looper.getMainLooper())
    private var activeCall: Call? = null
    private var localMatches = emptyList<LibraryEntry>()
    private var matches = emptyList<LibraryEntry>()

    override fun getCount() = matches.size
    override fun getItem(position: Int) = matches[position]
    override fun getItemId(position: Int) = getItem(position).id

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val entry = getItem(position)
        val icon = when (entry.kind) {
            "bookmark" -> R.drawable.ic_bookmark
            "shortcut" -> R.drawable.ic_home
            "search", "google" -> R.drawable.ic_search
            else -> R.drawable.ic_history
        }
        val subtitle = when (entry.kind) {
            "google" -> "Google suggestion"
            "search" -> "Recent search"
            else -> entry.url
        }
        return Ui.row(field.context, entry.title.ifBlank { entry.url }, subtitle, icon, singleLine = true) {}.apply {
            isClickable = false
            isFocusable = false
        }
    }

    private fun currentQuery(query: String) = field.adapter === this && foreground() &&
        field.hasFocus() && field.hasWindowFocus() && field.isShown && field.text.toString().trim() == query &&
        googleEnabled()

    private fun cancelRequest() {
        handler.removeCallbacksAndMessages(null)
        activeCall?.cancel()
        activeCall = null
    }

    fun cancel() {
        cancelRequest()
        if (matches != localMatches) {
            matches = localMatches
            notifyDataSetChanged()
        }
    }

    private fun requestGoogle(query: String) {
        if (query.length !in 2..200 || !isSearchQuery(query)) return
        handler.postDelayed({
            if (!currentQuery(query)) return@postDelayed
            val call = GoogleSuggestions.call(query)
            activeCall = call
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    handler.post { if (activeCall === call) activeCall = null }
                }

                override fun onResponse(call: Call, response: Response) {
                    val suggestions = response.use { runCatching { GoogleSuggestions.read(it) }.getOrDefault(emptyList()) }
                    handler.post {
                        if (activeCall !== call) return@post
                        activeCall = null
                        if (!currentQuery(query) || suggestions.isEmpty()) return@post
                        val seen = localMatches.filter { it.kind == "search" }.map { it.title.lowercase(Locale.ROOT) }.toHashSet()
                        val remote = suggestions.filter { seen.add(it.lowercase(Locale.ROOT)) }.take(6)
                            .mapIndexed { index, title -> LibraryEntry(-index.toLong() - 1, "google", title, "", "", 0) }
                        if (remote.isEmpty()) return@post
                        matches = localMatches.take(6) + remote
                        notifyDataSetChanged()
                        field.showDropDown()
                    }
                }
            })
        }, 300)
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
            val query = constraint?.toString()?.trim().orEmpty()
            if (field.adapter !== this@SearchSuggestions || field.text.toString().trim() != query) return
            cancelRequest()
            localMatches = (results.values as? List<*>)?.filterIsInstance<LibraryEntry>().orEmpty()
            matches = localMatches
            notifyDataSetChanged()
            if (currentQuery(query)) requestGoogle(query)
        }

        override fun convertResultToString(resultValue: Any?): CharSequence {
            val entry = resultValue as? LibraryEntry ?: return ""
            return if (entry.kind in listOf("search", "google")) entry.title else entry.url
        }
    }

    override fun getFilter() = suggestionsFilter
}
