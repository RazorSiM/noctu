package wtf.raz.noctu.renderer

import android.graphics.RectF
import wtf.raz.noctu.epub.LinkTarget

/** Coordinate hit-testing for footnotes, internal links, images, and word tokens. */
object PageHitTester {
    sealed interface HitResult {
        data class FootnoteHit(val href: String, val fragmentId: String) : HitResult
        data class InternalLinkHit(val href: String, val fragmentId: String?) : HitResult
        data class ImageHit(val href: String, val alt: String) : HitResult
        data class WordHit(val word: String, val charOffset: Int, val boundsPx: RectF) : HitResult
        data object None : HitResult
    }

    fun hitTest(
        page: RenderedPage,
        xPx: Float,
        yPx: Float,
        horizontalMarginPx: Float,
        verticalMarginPx: Float,
    ): HitResult {
        val contentX = xPx - horizontalMarginPx
        val contentY = yPx - verticalMarginPx

        for (element in page.elements) {
            if (element is PageElement.ImageSlice) {
                if (contentX in element.leftPx..(element.leftPx + element.widthPx) &&
                    contentY in element.topPx..(element.topPx + element.heightPx)
                ) {
                    return HitResult.ImageHit(href = element.href, alt = element.alt)
                }
            }
        }

        for (element in page.elements) {
            if (element !is PageElement.TextSlice) continue
            val sliceTop = element.topPx
            val sliceBottom = sliceTop + element.heightPx
            if (contentY < sliceTop || contentY > sliceBottom) continue

            val layoutTopOffset = element.layout.getLineTop(element.startLine)
            val localY = (contentY - sliceTop + layoutTopOffset).toInt()
            val line = element.layout.getLineForVertical(localY)
                .coerceIn(element.startLine, element.endLine)
            val localX = contentX - element.leftOffsetPx
            val lineLeft = element.layout.getLineLeft(line)
            val lineRight = element.layout.getLineRight(line)
            if (localX < lineLeft - 8f || localX > lineRight + 8f) continue

            val clampedX = localX.coerceAtLeast(0f)
            val charIndex = element.layout.getOffsetForHorizontal(line, clampedX)
                .coerceIn(0, element.layout.text.length)

            val matchingSpan = element.spans.firstOrNull { span ->
                charIndex in span.startChar until span.endChar ||
                    (
                        charIndex == span.endChar &&
                            element.layout.getLineForOffset(span.endChar) == line &&
                            clampedX >= element.layout.getPrimaryHorizontal(span.startChar) - 4f &&
                            clampedX <= element.layout.getPrimaryHorizontal(span.endChar) + 4f
                        )
            }
            if (matchingSpan != null) {
                return when (val target = matchingSpan.target) {
                    is LinkTarget.Footnote -> HitResult.FootnoteHit(target.href, target.fragmentId)
                    is LinkTarget.Internal -> HitResult.InternalLinkHit(target.href, target.fragmentId)
                }
            }

            val wordHit = extractWordAt(
                text = element.layout.text,
                index = charIndex,
                element = element,
                line = line,
                horizontalMarginPx = horizontalMarginPx,
                verticalMarginPx = verticalMarginPx,
            )
            if (wordHit != null) return wordHit
        }

        return HitResult.None
    }

    private fun extractWordAt(
        text: CharSequence,
        index: Int,
        element: PageElement.TextSlice,
        line: Int,
        horizontalMarginPx: Float,
        verticalMarginPx: Float,
    ): HitResult.WordHit? {
        if (text.isEmpty()) return null
        var probe = index.coerceIn(0, text.lastIndex)
        if (!isWordChar(text[probe]) && probe > 0 && isWordChar(text[probe - 1])) {
            probe--
        }
        if (!isWordChar(text[probe])) return null

        var start = probe
        while (start > 0 && isWordChar(text[start - 1])) start--
        var end = probe + 1
        while (end < text.length && isWordChar(text[end])) end++

        val word = text.subSequence(start, end).toString()
        if (word.isBlank()) return null

        val left = horizontalMarginPx + element.leftOffsetPx + element.layout.getPrimaryHorizontal(start)
        val right = horizontalMarginPx + element.leftOffsetPx + element.layout.getPrimaryHorizontal(end.coerceAtMost(element.layout.getLineEnd(line)))
        val top = verticalMarginPx + element.topPx + (element.layout.getLineTop(line) - element.layout.getLineTop(element.startLine))
        val bottom = verticalMarginPx + element.topPx + (element.layout.getLineBottom(line) - element.layout.getLineTop(element.startLine))

        return HitResult.WordHit(
            word = word,
            charOffset = element.blockStartCharOffset + start,
            boundsPx = RectF(minOf(left, right), top, maxOf(left, right), bottom),
        )
    }

    private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '\'' || c == '’' || c == '-'
}
