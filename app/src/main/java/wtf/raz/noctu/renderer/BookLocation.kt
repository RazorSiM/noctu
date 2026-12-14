package wtf.raz.noctu.renderer

import wtf.raz.noctu.epub.BookBlock
import wtf.raz.noctu.epub.ParsedChapter

/** Deterministic position inside an EPUB Book. */
data class BookLocation(
    val chapterIndex: Int,
    val charOffset: Int,
)

/**
 * Maps native Noctu [BookLocation] positions to/from KOReader `kosync` percentages
 * and best-effort CREngine XPointers.
 */
object KoSyncLocationMapper {
    private val DOC_FRAGMENT_REGEX = Regex("""DocFragment\[(\d+)]""")
    private val PARAGRAPH_REGEX = Regex("""/p\[(\d+)]""")
    private val TEXT_OFFSET_REGEX = Regex("""text\(\)(?:\[\d+])?\.(\d+)""")

    fun toPercentage(location: BookLocation, chapterCharCounts: List<Int>): Float {
        if (chapterCharCounts.isEmpty()) return 0f
        val total = chapterCharCounts.sumOf { it.coerceAtLeast(1).toLong() }.coerceAtLeast(1L)
        val safeChapter = location.chapterIndex.coerceIn(0, chapterCharCounts.lastIndex)
        var prefixChars = 0L
        for (i in 0 until safeChapter) {
            prefixChars += chapterCharCounts[i].coerceAtLeast(1)
        }
        val inChapter = location.charOffset.coerceIn(0, chapterCharCounts[safeChapter].coerceAtLeast(1))
        return ((prefixChars + inChapter).toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    fun fromPercentage(percentage: Float, chapterCharCounts: List<Int>): BookLocation {
        if (chapterCharCounts.isEmpty()) return BookLocation(0, 0)
        val clamped = percentage.coerceIn(0f, 1f)
        val total = chapterCharCounts.sumOf { it.coerceAtLeast(1).toLong() }.coerceAtLeast(1L)
        val targetGlobal = (clamped * total).toLong()

        var running = 0L
        for (index in chapterCharCounts.indices) {
            val len = chapterCharCounts[index].coerceAtLeast(1)
            if (targetGlobal <= running + len || index == chapterCharCounts.lastIndex) {
                val localOffset = (targetGlobal - running).toInt().coerceIn(0, len)
                return BookLocation(chapterIndex = index, charOffset = localOffset)
            }
            running += len
        }
        return BookLocation(0, 0)
    }

    fun toBestEffortXPointer(location: BookLocation, chapter: ParsedChapter): String {
        val docIndex = location.chapterIndex + 1
        val blocks = chapter.blocks
        if (blocks.isEmpty()) return "/body/DocFragment[$docIndex]/body/p[1]/text().0"

        var blockIdx = blocks.indexOfLast { it.startCharOffset <= location.charOffset }
        if (blockIdx < 0) blockIdx = 0
        val block = blocks[blockIdx]
        val offsetInBlock = (location.charOffset - block.startCharOffset).coerceAtLeast(0)

        if (block.textAnchors.isNotEmpty()) {
            val anchor = block.textAnchors.lastOrNull { it.startOffsetInBlock <= offsetInBlock }
                ?: block.textAnchors.first()
            val localOffset = (offsetInBlock - anchor.startOffsetInBlock).coerceIn(0, anchor.textLength)
            return "/body/DocFragment[$docIndex]/body/${anchor.domPath}.$localOffset"
        }

        val domPath = block.domPath
        if (!domPath.isNullOrBlank()) {
            return "/body/DocFragment[$docIndex]/body/$domPath"
        }

        val paraNumber = blocks.take(blockIdx + 1)
            .count { it is BookBlock.Paragraph || it is BookBlock.Heading || it is BookBlock.Blockquote }
            .coerceAtLeast(1)

        return "/body/DocFragment[$docIndex]/body/p[$paraNumber]/text().$offsetInBlock"
    }

    fun fromRemoteProgress(
        xpointer: String?,
        percentage: Float,
        chapterCharCounts: List<Int>,
    ): BookLocation {
        if (chapterCharCounts.isEmpty()) return BookLocation(0, 0)
        val byPercent = fromPercentage(percentage, chapterCharCounts)
        if (xpointer.isNullOrBlank()) return byPercent

        val docMatch = DOC_FRAGMENT_REGEX.find(xpointer) ?: return byPercent
        val fragmentIndex = docMatch.groupValues[1].toIntOrNull()?.minus(1) ?: return byPercent
        if (fragmentIndex !in chapterCharCounts.indices) return byPercent

        // If XPointer points to the same chapter (or ±1), blend paragraph/offset hint when available;
        // otherwise trust percentage for cross-engine safety when DocFragment counts differ.
        return if (kotlin.math.abs(fragmentIndex - byPercent.chapterIndex) <= 1) {
            val chapterLen = chapterCharCounts[fragmentIndex].coerceAtLeast(1)
            val paraHint = PARAGRAPH_REGEX.find(xpointer)?.groupValues?.get(1)?.toIntOrNull()
            val textOffsetHint = TEXT_OFFSET_REGEX.find(xpointer)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val estimatedOffset = if (fragmentIndex == byPercent.chapterIndex) {
                byPercent.charOffset
            } else if (paraHint != null) {
                ((paraHint - 1).coerceAtLeast(0) * 180 + textOffsetHint).coerceIn(0, chapterLen)
            } else {
                0
            }
            BookLocation(chapterIndex = fragmentIndex, charOffset = estimatedOffset)
        } else {
            byPercent
        }
    }
}
