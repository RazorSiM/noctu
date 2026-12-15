package wtf.raz.noctu.renderer

import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.SuperscriptSpan
import android.text.style.TypefaceSpan
import androidx.compose.ui.graphics.toArgb
import wtf.raz.noctu.core.prefs.HyphenationMode
import wtf.raz.noctu.core.prefs.LayoutPreferences
import wtf.raz.noctu.core.prefs.TextAlignment
import wtf.raz.noctu.epub.BookBlock
import wtf.raz.noctu.epub.LinkTarget
import wtf.raz.noctu.epub.ParsedChapter
import wtf.raz.noctu.epub.StyledRun
import wtf.raz.noctu.ui.theme.NoctuColors
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Native Android `StaticLayout` paginator converting normalized EPUB [ParsedChapter] blocks
 * into vertically unclipped [RenderedPage] slices.
 */
object ChapterPaginator {
    fun paginate(
        chapter: ParsedChapter,
        layoutPrefs: LayoutPreferences,
        colors: NoctuColors,
        viewport: ViewportSpec,
        typeface: Typeface,
        imageAspectRatio: (String) -> Float? = { null },
        languageTag: String? = null,
    ): List<RenderedPage> {
        val hMarginPx = (layoutPrefs.horizontalMarginDp * viewport.density).roundToInt()
        val vMarginPx = (layoutPrefs.verticalMarginDp * viewport.density).roundToInt()
        val contentWidthPx = (viewport.widthPx - 2 * hMarginPx).coerceAtLeast(100)
        val contentHeightPx = (viewport.heightPx - 2 * vMarginPx).coerceAtLeast(100)

        val resolvedLocale = languageTag?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { Locale.forLanguageTag(it) }
            ?.takeIf { it.language.isNotEmpty() }
            ?: Locale.getDefault()

        val bodyTextPx = layoutPrefs.fontSizeSp * viewport.scaledDensity
        val bodyPaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = bodyTextPx
            color = colors.ink.toArgb()
            textLocale = resolvedLocale
            TypefaceResolver.applyWeightVariation(this, layoutPrefs.fontWeight)
        }

        val indentPx = (bodyTextPx * 1.45f).roundToInt()
        val quoteIndentPx = (16f * viewport.density)
        val blockGapPx = (bodyTextPx * 0.45f)
        val headingTopGapPx = (bodyTextPx * 0.9f)
        val headingBottomGapPx = (bodyTextPx * 0.55f)
        val accentArgb = colors.accent.toArgb()
        val strongArgb = colors.inkStrong.toArgb()
        val mutedArgb = colors.inkMuted.toArgb()

        val pages = ArrayList<PageDraft>()
        var current = PageDraft(startCharOffset = 0)
        var cursorY = 0f

        fun flushPage(nextStartChar: Int) {
            if (current.elements.isNotEmpty()) {
                pages.add(current)
            }
            current = PageDraft(startCharOffset = nextStartChar)
            cursorY = 0f
        }

        fun paginateLayout(
            layout: StaticLayout,
            leftOffsetPx: Float,
            blockStartCharOffset: Int,
            blockCharLength: Int,
            spans: List<InteractiveSpan>,
            isBlockquote: Boolean = false,
            accentBarColor: Int? = null,
            gapBeforePx: Float = 0f,
            gapAfterPx: Float = 0f,
        ) {
            if (cursorY > 0f && gapBeforePx > 0f) {
                cursorY += gapBeforePx
            }

            var line = 0
            val totalLines = layout.lineCount
            while (line < totalLines) {
                val sliceTopInLayout = layout.getLineTop(line)
                var endLine = line - 1
                for (candidate in line until totalLines) {
                    val candidateHeight = (layout.getLineBottom(candidate) - sliceTopInLayout).toFloat()
                    if (cursorY + candidateHeight <= contentHeightPx) {
                        endLine = candidate
                    } else {
                        break
                    }
                }

                if (endLine < line) {
                    if (current.elements.isNotEmpty()) {
                        val lineStartChar = blockStartCharOffset + layout.getLineStart(line)
                        flushPage(nextStartChar = lineStartChar)
                        continue
                    } else {
                        // Single giant line fallback: always place at least one line so we never infinite-loop.
                        endLine = line
                    }
                }

                val sliceHeight = (layout.getLineBottom(endLine) - sliceTopInLayout).toFloat()
                val sliceStartChar = blockStartCharOffset + layout.getLineStart(line)
                val sliceEndChar = blockStartCharOffset + layout.getLineEnd(endLine)
                if (current.elements.isEmpty()) {
                    current.startCharOffset = sliceStartChar
                }
                current.endCharOffset = maxOf(current.endCharOffset, sliceEndChar)

                current.elements.add(
                    PageElement.TextSlice(
                        layout = layout,
                        startLine = line,
                        endLine = endLine,
                        topPx = cursorY,
                        leftOffsetPx = leftOffsetPx,
                        blockStartCharOffset = blockStartCharOffset,
                        spans = spans,
                        isBlockquote = isBlockquote,
                        accentBarColor = accentBarColor,
                    ),
                )

                cursorY += sliceHeight
                line = endLine + 1
                if (line < totalLines) {
                    val nextChar = blockStartCharOffset + layout.getLineStart(line)
                    flushPage(nextStartChar = nextChar)
                }
            }

            if (cursorY > 0f) {
                cursorY += gapAfterPx
                if (cursorY >= contentHeightPx) {
                    flushPage(nextStartChar = blockStartCharOffset + blockCharLength)
                }
            }
        }

        for (block in chapter.blocks) {
            when (block) {
                is BookBlock.Heading -> {
                    val scale = when (block.level) {
                        1 -> 1.42f
                        2 -> 1.24f
                        3 -> 1.12f
                        else -> 1.05f
                    }
                    val headingPaint = TextPaint(bodyPaint).apply {
                        textSize = bodyTextPx * scale
                        color = strongArgb
                        TypefaceResolver.applyWeightVariation(this, (layoutPrefs.fontWeight + 120).coerceAtMost(700))
                    }
                    val spans = ArrayList<InteractiveSpan>()
                    val ssb = buildSpannable(block.runs, accentArgb, strongArgb, spans)
                    val layout = buildStaticLayout(
                        text = ssb,
                        paint = headingPaint,
                        widthPx = contentWidthPx,
                        lineSpacing = (layoutPrefs.lineSpacing * 0.85f).coerceAtLeast(1.15f),
                        justify = false,
                        hyphenation = HyphenationMode.OFF,
                    )
                    // Keep headings with at least two following body lines to prevent orphaned headings at page bottom.
                    val minFollowingBodyPx = bodyTextPx * layoutPrefs.lineSpacing * 2f
                    if (current.elements.isNotEmpty() &&
                        cursorY + headingTopGapPx + layout.height + headingBottomGapPx + minFollowingBodyPx > contentHeightPx
                    ) {
                        flushPage(nextStartChar = block.startCharOffset)
                    }
                    paginateLayout(
                        layout = layout,
                        leftOffsetPx = 0f,
                        blockStartCharOffset = block.startCharOffset,
                        blockCharLength = ssb.length,
                        spans = spans,
                        gapBeforePx = headingTopGapPx,
                        gapAfterPx = headingBottomGapPx,
                    )
                }

                is BookBlock.Paragraph -> {
                    val spans = ArrayList<InteractiveSpan>()
                    val ssb = buildSpannable(block.runs, accentArgb, strongArgb, spans)
                    if (layoutPrefs.publisherIndents && !block.firstAfterHeading && ssb.isNotEmpty()) {
                        ssb.setSpan(LeadingMarginSpan.Standard(indentPx, 0), 0, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    val layout = buildStaticLayout(
                        text = ssb,
                        paint = bodyPaint,
                        widthPx = contentWidthPx,
                        lineSpacing = layoutPrefs.lineSpacing,
                        justify = layoutPrefs.alignment == TextAlignment.JUSTIFIED,
                        hyphenation = layoutPrefs.hyphenation,
                    )
                    paginateLayout(
                        layout = layout,
                        leftOffsetPx = 0f,
                        blockStartCharOffset = block.startCharOffset,
                        blockCharLength = ssb.length,
                        spans = spans,
                        gapAfterPx = if (layoutPrefs.publisherIndents) blockGapPx * 0.35f else blockGapPx,
                    )
                }

                is BookBlock.Blockquote -> {
                    val quotePaint = TextPaint(bodyPaint).apply {
                        color = mutedArgb
                    }
                    val quoteWidth = (contentWidthPx - quoteIndentPx.roundToInt()).coerceAtLeast(80)
                    val spans = ArrayList<InteractiveSpan>()
                    val ssb = buildSpannable(block.runs, accentArgb, strongArgb, spans)
                    val layout = buildStaticLayout(
                        text = ssb,
                        paint = quotePaint,
                        widthPx = quoteWidth,
                        lineSpacing = layoutPrefs.lineSpacing,
                        justify = layoutPrefs.alignment == TextAlignment.JUSTIFIED,
                        hyphenation = layoutPrefs.hyphenation,
                    )
                    paginateLayout(
                        layout = layout,
                        leftOffsetPx = quoteIndentPx,
                        blockStartCharOffset = block.startCharOffset,
                        blockCharLength = ssb.length,
                        spans = spans,
                        isBlockquote = true,
                        accentBarColor = accentArgb,
                        gapBeforePx = blockGapPx * 0.7f,
                        gapAfterPx = blockGapPx * 0.9f,
                    )
                }

                is BookBlock.ListBlock -> {
                    var itemOffset = block.startCharOffset
                    block.items.forEachIndexed { idx, itemRuns ->
                        val prefix = if (block.ordered) "${idx + 1}. " else "• "
                        val prefixedRuns = listOf(StyledRun(prefix)) + itemRuns
                        val spans = ArrayList<InteractiveSpan>()
                        val ssb = buildSpannable(prefixedRuns, accentArgb, strongArgb, spans)
                        ssb.setSpan(LeadingMarginSpan.Standard(0, indentPx), 0, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        val layout = buildStaticLayout(
                            text = ssb,
                            paint = bodyPaint,
                            widthPx = contentWidthPx,
                            lineSpacing = layoutPrefs.lineSpacing,
                            justify = false,
                            hyphenation = layoutPrefs.hyphenation,
                        )
                        paginateLayout(
                            layout = layout,
                            leftOffsetPx = 0f,
                            blockStartCharOffset = itemOffset,
                            blockCharLength = ssb.length,
                            spans = spans,
                            gapAfterPx = blockGapPx * 0.35f,
                        )
                        itemOffset += itemRuns.sumOf { it.text.length } + 1
                    }
                }

                is BookBlock.ImageBlock -> {
                    val aspect = (imageAspectRatio(block.href) ?: 1.35f).coerceIn(0.4f, 3.0f)
                    val maxImgHeight = contentHeightPx * 0.58f
                    var drawWidth = contentWidthPx.toFloat()
                    var drawHeight = drawWidth / aspect
                    if (drawHeight > maxImgHeight) {
                        drawHeight = maxImgHeight
                        drawWidth = drawHeight * aspect
                    }
                    val totalSlotHeight = drawHeight + blockGapPx
                    if (cursorY > 0f && cursorY + totalSlotHeight > contentHeightPx) {
                        flushPage(nextStartChar = block.startCharOffset)
                    }
                    if (current.elements.isEmpty()) {
                        current.startCharOffset = block.startCharOffset
                    }
                    current.endCharOffset = maxOf(current.endCharOffset, block.startCharOffset + 1)
                    current.endCharOffset = maxOf(current.endCharOffset, block.startCharOffset + 1)
                    val leftPx = (contentWidthPx - drawWidth) / 2f
                    current.elements.add(
                        PageElement.ImageSlice(
                            href = block.href,
                            alt = block.alt,
                            topPx = cursorY + blockGapPx * 0.3f,
                            leftPx = leftPx,
                            widthPx = drawWidth,
                            heightPx = drawHeight,
                            charOffset = block.startCharOffset,
                        ),
                    )
                    cursorY += totalSlotHeight
                }

                is BookBlock.SimpleTable -> {
                    val tableText = block.rows.joinToString("\n") { row -> row.joinToString("  ·  ") }
                    val tablePaint = TextPaint(bodyPaint).apply {
                        textSize = bodyTextPx * 0.88f
                    }
                    val ssb = SpannableStringBuilder(tableText)
                    val layout = buildStaticLayout(
                        text = ssb,
                        paint = tablePaint,
                        widthPx = contentWidthPx,
                        lineSpacing = 1.35f,
                        justify = false,
                        hyphenation = HyphenationMode.OFF,
                    )
                    paginateLayout(
                        layout = layout,
                        leftOffsetPx = 0f,
                        blockStartCharOffset = block.startCharOffset,
                        blockCharLength = ssb.length,
                        spans = emptyList(),
                        gapBeforePx = blockGapPx * 0.5f,
                        gapAfterPx = blockGapPx * 0.7f,
                    )
                }

                is BookBlock.HorizontalRule -> {
                    val ruleHeight = blockGapPx * 1.4f
                    if (cursorY > 0f && cursorY + ruleHeight > contentHeightPx) {
                        flushPage(nextStartChar = block.startCharOffset)
                    }
                    if (current.elements.isEmpty()) {
                        current.startCharOffset = block.startCharOffset
                    }
                    current.endCharOffset = maxOf(current.endCharOffset, block.startCharOffset + 1)
                    val y = cursorY + ruleHeight / 2f
                    val inset = contentWidthPx * 0.25f
                    current.elements.add(
                        PageElement.RuleSlice(
                            yPx = y,
                            leftPx = inset,
                            rightPx = contentWidthPx - inset,
                        ),
                    )
                    cursorY += ruleHeight
                }
            }
        }

        if (current.elements.isNotEmpty() || pages.isEmpty()) {
            pages.add(current)
        }

        val totalPages = pages.size
        return pages.mapIndexed { index, draft ->
            RenderedPage(
                chapterIndex = chapter.spineIndex,
                pageIndexInChapter = index,
                totalPagesInChapter = totalPages,
                startCharOffset = draft.startCharOffset,
                endCharOffset = maxOf(draft.startCharOffset, draft.endCharOffset),
                elements = draft.elements,
            )
        }
    }

    fun findPageIndexForOffset(pages: List<RenderedPage>, charOffset: Int): Int {
        if (pages.isEmpty()) return 0
        val idx = pages.indexOfLast { it.startCharOffset <= charOffset }
        return if (idx >= 0) idx else 0
    }

    private fun buildSpannable(
        runs: List<StyledRun>,
        accentArgb: Int,
        strongArgb: Int,
        outSpans: MutableList<InteractiveSpan>,
    ): SpannableStringBuilder {
        val ssb = SpannableStringBuilder()
        for (run in runs) {
            val start = ssb.length
            ssb.append(run.text)
            val end = ssb.length
            if (end <= start) continue

            if (run.bold && run.italic) {
                ssb.setSpan(StyleSpan(Typeface.BOLD_ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (run.linkTarget == null) {
                    ssb.setSpan(ForegroundColorSpan(strongArgb), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } else if (run.bold) {
                ssb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (run.linkTarget == null) {
                    ssb.setSpan(ForegroundColorSpan(strongArgb), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } else if (run.italic) {
                ssb.setSpan(StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }

            if (run.monospace) {
                ssb.setSpan(TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(RelativeSizeSpan(0.9f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }

            if (run.superscript) {
                ssb.setSpan(SuperscriptSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(RelativeSizeSpan(0.72f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }

            val link = run.linkTarget
            if (link != null) {
                val color = if (link is LinkTarget.Footnote) accentArgb else strongArgb
                ssb.setSpan(ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                outSpans.add(InteractiveSpan(startChar = start, endChar = end, target = link))
            }
        }
        return ssb
    }

    /**
     * Converts a CSS-like em line-height ratio (e.g. `1.45f`) into an Android `StaticLayout`
     * multiplier normalized against [paint]'s intrinsic font metrics.
     */
    internal fun computeNormalizedLineSpacingMultiplier(
        paint: TextPaint,
        targetEmRatio: Float,
    ): Float {
        val fm = paint.fontMetricsInt
        val naturalLinePx = (fm.descent - fm.ascent + fm.leading).coerceAtLeast(1)
        val desiredLinePx = paint.textSize * targetEmRatio
        return (desiredLinePx / naturalLinePx).coerceAtLeast(0.75f)
    }

    private fun buildStaticLayout(
        text: CharSequence,
        paint: TextPaint,
        widthPx: Int,
        lineSpacing: Float,
        justify: Boolean,
        hyphenation: HyphenationMode = HyphenationMode.FULL,
    ): StaticLayout {
        val normalizedMultiplier = computeNormalizedLineSpacingMultiplier(paint, lineSpacing)
        val hyphenationFreq = when (hyphenation) {
            HyphenationMode.FULL -> Layout.HYPHENATION_FREQUENCY_FULL
            HyphenationMode.NORMAL -> Layout.HYPHENATION_FREQUENCY_NORMAL
            HyphenationMode.OFF -> Layout.HYPHENATION_FREQUENCY_NONE
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, normalizedMultiplier)
            .setIncludePad(false)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
            .setHyphenationFrequency(hyphenationFreq)
            .setJustificationMode(
                if (justify) LineBreaker.JUSTIFICATION_MODE_INTER_WORD else LineBreaker.JUSTIFICATION_MODE_NONE,
            )
            .build()
    }

    private class PageDraft(
        var startCharOffset: Int,
        var endCharOffset: Int = startCharOffset,
        val elements: MutableList<PageElement> = ArrayList(),
    )
}
