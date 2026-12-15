package wtf.raz.noctu.epub

sealed class EpubException(message: String, cause: Throwable? = null) : Exception(message, cause)

class InvalidEpubException(message: String, cause: Throwable? = null) : EpubException(message, cause)

class DrmProtectedException(
    message: String = "This EPUB is DRM-encrypted and cannot be opened in Noctu.",
) : EpubException(message)

class FixedLayoutUnsupportedException(
    message: String = "Fixed-layout EPUBs are not supported; Noctu reads reflowable EPUBs only.",
) : EpubException(message)

data class EpubMetadata(
    val title: String,
    val authors: List<String>,
    val language: String? = null,
    val description: String? = null,
    val coverHref: String? = null,
    val series: String? = null,
    val seriesIndex: Float? = null,
) {
    val authorDisplay: String
        get() = if (authors.isEmpty()) "Unknown author" else authors.joinToString(", ")
}

data class SpineItem(
    val id: String,
    val href: String,
    val mediaType: String,
    val linear: Boolean = true,
)

data class TocEntry(
    val title: String,
    val href: String,
    val fragmentId: String? = null,
    val level: Int = 0,
)

data class EpubBook(
    val metadata: EpubMetadata,
    val spine: List<SpineItem>,
    val toc: List<TocEntry>,
    val opfPath: String,
)

sealed interface LinkTarget {
    val href: String
    val fragmentId: String?

    data class Footnote(
        override val href: String,
        override val fragmentId: String,
    ) : LinkTarget

    data class Internal(
        override val href: String,
        override val fragmentId: String? = null,
    ) : LinkTarget
}

data class StyledRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val monospace: Boolean = false,
    val superscript: Boolean = false,
    val linkTarget: LinkTarget? = null,
)

data class DomTextAnchor(
    val startOffsetInBlock: Int,
    val textLength: Int,
    val domPath: String,
)

sealed interface BookBlock {
    val htmlId: String?
    val startCharOffset: Int
    val domPath: String?
    val textAnchors: List<DomTextAnchor>

    data class Heading(
        val level: Int,
        val runs: List<StyledRun>,
        override val htmlId: String? = null,
        override val startCharOffset: Int = 0,
        override val domPath: String? = null,
        override val textAnchors: List<DomTextAnchor> = emptyList(),
    ) : BookBlock

    data class Paragraph(
        val runs: List<StyledRun>,
        val firstAfterHeading: Boolean = false,
        override val htmlId: String? = null,
        override val startCharOffset: Int = 0,
        override val domPath: String? = null,
        override val textAnchors: List<DomTextAnchor> = emptyList(),
    ) : BookBlock

    data class Blockquote(
        val runs: List<StyledRun>,
        override val htmlId: String? = null,
        override val startCharOffset: Int = 0,
        override val domPath: String? = null,
        override val textAnchors: List<DomTextAnchor> = emptyList(),
    ) : BookBlock

    data class ListBlock(
        val items: List<List<StyledRun>>,
        val ordered: Boolean,
        override val htmlId: String? = null,
        override val startCharOffset: Int = 0,
        override val domPath: String? = null,
        override val textAnchors: List<DomTextAnchor> = emptyList(),
    ) : BookBlock

    data class ImageBlock(
        val href: String,
        val alt: String,
        override val htmlId: String? = null,
        override val startCharOffset: Int = 0,
        override val domPath: String? = null,
        override val textAnchors: List<DomTextAnchor> = emptyList(),
    ) : BookBlock

    data class SimpleTable(
        val rows: List<List<String>>,
        override val htmlId: String? = null,
        override val startCharOffset: Int = 0,
        override val domPath: String? = null,
        override val textAnchors: List<DomTextAnchor> = emptyList(),
    ) : BookBlock

    data class HorizontalRule(
        override val htmlId: String? = null,
        override val startCharOffset: Int = 0,
        override val domPath: String? = null,
        override val textAnchors: List<DomTextAnchor> = emptyList(),
    ) : BookBlock
}

data class ParsedChapter(
    val spineIndex: Int,
    val href: String,
    val title: String?,
    val blocks: List<BookBlock>,
    val footnotesById: Map<String, String>,
    val totalChars: Int,
)

internal fun BookBlock.plainText(): String = when (this) {
    is BookBlock.Heading -> runs.joinToString("") { it.text }
    is BookBlock.Paragraph -> runs.joinToString("") { it.text }
    is BookBlock.Blockquote -> runs.joinToString("") { it.text }
    is BookBlock.ListBlock -> items.joinToString(" ") { item -> item.joinToString("") { it.text } }
    is BookBlock.SimpleTable -> rows.joinToString(" ") { it.joinToString(" ") }
    is BookBlock.ImageBlock, is BookBlock.HorizontalRule -> ""
}
