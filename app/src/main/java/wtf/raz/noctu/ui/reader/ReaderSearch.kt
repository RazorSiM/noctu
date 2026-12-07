package wtf.raz.noctu.ui.reader

import wtf.raz.noctu.epub.EpubArchive
import wtf.raz.noctu.epub.EpubBook
import wtf.raz.noctu.epub.EpubParser
import wtf.raz.noctu.epub.ParsedChapter
import wtf.raz.noctu.epub.plainText
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

data class InBookSearchMatch(
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val snippet: String,
)

/** Lightweight streaming-style in-book text search across parsed spine chapters. */
object ReaderSearch {
    suspend fun searchBook(
        archive: EpubArchive,
        book: EpubBook,
        query: String,
        maxMatches: Int = 60,
    ): List<InBookSearchMatch> {
        val needle = query.trim()
        if (needle.length < 2) return emptyList()

        val results = ArrayList<InBookSearchMatch>()
        for (index in book.spine.indices) {
            coroutineContext.ensureActive()
            val spineItem = book.spine[index]
            val chapter = runCatching { EpubParser.parseChapter(archive, spineItem, index) }.getOrNull() ?: continue
            val chapterMatches = searchChapter(chapter, needle, maxMatches - results.size)
            results.addAll(chapterMatches)
            if (results.size >= maxMatches) break
        }
        return results
    }

    fun searchChapter(
        chapter: ParsedChapter,
        query: String,
        limit: Int = 60,
    ): List<InBookSearchMatch> {
        val needle = query.trim()
        if (needle.isEmpty() || limit <= 0) return emptyList()

        val chapterTitle = chapter.title ?: "Chapter ${chapter.spineIndex + 1}"
        val results = ArrayList<InBookSearchMatch>()

        for (block in chapter.blocks) {
            val text = block.plainText()
            if (text.isEmpty()) continue
            var searchFrom = 0
            while (results.size < limit) {
                val found = text.indexOf(needle, startIndex = searchFrom, ignoreCase = true)
                if (found < 0) break
                val startSnippet = (found - 32).coerceAtLeast(0)
                val endSnippet = (found + needle.length + 48).coerceAtMost(text.length)
                val prefix = if (startSnippet > 0) "…" else ""
                val suffix = if (endSnippet < text.length) "…" else ""
                val snippet = prefix + text.substring(startSnippet, endSnippet).trim() + suffix
                results.add(
                    InBookSearchMatch(
                        chapterIndex = chapter.spineIndex,
                        chapterTitle = chapterTitle,
                        charOffset = block.startCharOffset + found,
                        snippet = snippet,
                    ),
                )
                searchFrom = found + needle.length
            }
            if (results.size >= limit) break
        }
        return results
    }
}
