package wtf.raz.noctu.renderer

import android.text.StaticLayout
import wtf.raz.noctu.epub.LinkTarget

data class ViewportSpec(
    val widthPx: Int,
    val heightPx: Int,
    val density: Float,
    val scaledDensity: Float,
)

data class InteractiveSpan(
    val startChar: Int,
    val endChar: Int,
    val target: LinkTarget,
)

sealed interface PageElement {
    data class TextSlice(
        val layout: StaticLayout,
        val startLine: Int,
        val endLine: Int,
        val topPx: Float,
        val leftOffsetPx: Float,
        val blockStartCharOffset: Int,
        val spans: List<InteractiveSpan>,
        val isBlockquote: Boolean = false,
        val accentBarColor: Int? = null,
    ) : PageElement {
        val heightPx: Float
            get() = (layout.getLineBottom(endLine) - layout.getLineTop(startLine)).toFloat()
    }

    data class ImageSlice(
        val href: String,
        val alt: String,
        val topPx: Float,
        val leftPx: Float,
        val widthPx: Float,
        val heightPx: Float,
        val charOffset: Int,
    ) : PageElement

    data class RuleSlice(
        val yPx: Float,
        val leftPx: Float,
        val rightPx: Float,
    ) : PageElement
}

data class RenderedPage(
    val chapterIndex: Int,
    val pageIndexInChapter: Int,
    val totalPagesInChapter: Int,
    val startCharOffset: Int,
    val endCharOffset: Int,
    val elements: List<PageElement>,
)
