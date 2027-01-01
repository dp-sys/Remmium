package com.remmium

internal enum class ShortcutSort(val key: String, val label: String) {
    OLDEST("oldest", "Old to new"),
    NEWEST("newest", "New to old"),
    CUSTOM("custom", "Custom");

    fun ordered(entries: List<LibraryEntry>): List<LibraryEntry> {
        val oldest = compareBy<LibraryEntry> { it.time }.thenBy { it.id }
        return when (this) {
            OLDEST -> entries.sortedWith(oldest)
            NEWEST -> entries.sortedWith(oldest.reversed())
            CUSTOM -> entries.sortedWith(compareBy<LibraryEntry> { if (it.shortcutPosition > 0) it.shortcutPosition else Int.MAX_VALUE }.then(oldest))
        }
    }

    companion object {
        const val KEY = "shortcutSort"
        fun selected(store: BrowserStore) = entries.firstOrNull { it.key == store.text(KEY) } ?: OLDEST
    }
}
