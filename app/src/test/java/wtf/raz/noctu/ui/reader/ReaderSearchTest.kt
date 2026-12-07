package wtf.raz.noctu.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import wtf.raz.noctu.epub.BookBlock
import wtf.raz.noctu.epub.ParsedChapter
import wtf.raz.noctu.epub.StyledRun

class ReaderSearchTest {
    @Test
    fun searchesCaseInsensitivelyAndBuildsContextSnippets() {
        val chapter = ParsedChapter(
            spineIndex = 2,
            href = "ch3.xhtml",
            title = "The Spouter-Inn",
            blocks = listOf(
                BookBlock.Paragraph(
                    runs = listOf(
                        StyledRun("Entering that gable-ended Spouter-Inn, you found yourself in a wide, low, straggling entry with old-fashioned wainscot."),
                    ),
                    startCharOffset = 100,
                ),
            ),
            footnotesById = emptyMap(),
            totalChars = 225,
        )

        val matches = ReaderSearch.searchChapter(chapter, "spouter-inn")
        assertEquals(1, matches.size)
        val match = matches.first()
        assertEquals(2, match.chapterIndex)
        assertEquals("The Spouter-Inn", match.chapterTitle)
        assertTrue(match.charOffset > 100)
        assertTrue(match.snippet.contains("Spouter-Inn"))
    }
}
