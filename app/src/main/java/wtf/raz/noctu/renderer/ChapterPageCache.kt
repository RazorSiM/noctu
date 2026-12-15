package wtf.raz.noctu.renderer

import wtf.raz.noctu.core.prefs.LayoutPreferences

/** Bounded LRU cache (current ± 1 chapter) keeping reader memory footprint minimal. */
class ChapterPageCache(
    private val maxEntries: Int = 3,
) {
    data class Key(
        val bookId: String,
        val chapterIndex: Int,
        val layoutPrefs: LayoutPreferences,
        val viewport: ViewportSpec,
    )

    private val map = object : LinkedHashMap<Key, List<RenderedPage>>(maxEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, List<RenderedPage>>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(key: Key): List<RenderedPage>? = map[key]

    @Synchronized
    fun put(key: Key, pages: List<RenderedPage>) {
        map[key] = pages
    }

    @Synchronized
    fun size(): Int = map.size

    @Synchronized
    fun clearForBook(bookId: String) {
        map.keys.removeAll { it.bookId == bookId }
    }

    @Synchronized
    fun clear() {
        map.clear()
    }
}
