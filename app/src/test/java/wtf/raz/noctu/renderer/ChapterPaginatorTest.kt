package wtf.raz.noctu.renderer

import android.graphics.Typeface
import android.text.TextPaint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import wtf.raz.noctu.core.prefs.HyphenationMode
import wtf.raz.noctu.core.prefs.LayoutPreferences
import wtf.raz.noctu.epub.BookBlock
import wtf.raz.noctu.epub.LinkTarget
import wtf.raz.noctu.epub.ParsedChapter
import wtf.raz.noctu.epub.StyledRun
import wtf.raz.noctu.ui.theme.OledWarmColors
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChapterPaginatorTest {
    private val viewport = ViewportSpec(
        widthPx = 900,
        heightPx = 1200,
        density = 2.625f,
        scaledDensity = 2.625f,
    )

    @Test
    fun paginatesWithoutVerticalLineClippingAndPreservesOffsetOnFontChange() {
        val sampleSentence = "Whenever I find myself growing grim about the mouth; whenever it is a damp, drizzly November in my soul. "
        val blocks = buildList {
            add(BookBlock.Heading(1, listOf(StyledRun("Loomings")), startCharOffset = 0))
            var offset = 9
            repeat(120) { idx ->
                val text = sampleSentence.repeat(3)
                add(
                    BookBlock.Paragraph(
                        runs = listOf(StyledRun(text)),
                        firstAfterHeading = idx == 0,
                        startCharOffset = offset,
                    ),
                )
                offset += text.length + 1
            }
        }
        val chapter = ParsedChapter(
            spineIndex = 0,
            href = "ch1.xhtml",
            title = "Loomings",
            blocks = blocks,
            footnotesById = emptyMap(),
            totalChars = blocks.last().startCharOffset + 320,
        )

        val defaultPrefs = LayoutPreferences(fontSizeSp = 18f)
        val pagesSmall = ChapterPaginator.paginate(chapter, defaultPrefs, OledWarmColors, viewport, Typeface.SERIF)
        assertTrue("Expected multi-page chapter", pagesSmall.size >= 2)

        val contentHeightPx = viewport.heightPx - 2 * (defaultPrefs.verticalMarginDp * viewport.density).roundToInt()
        for (page in pagesSmall) {
            for (element in page.elements) {
                if (element is PageElement.TextSlice) {
                    assertTrue(
                        "Line bottom ${element.topPx + element.heightPx} exceeded $contentHeightPx",
                        element.topPx + element.heightPx <= contentHeightPx + 0.5f,
                    )
                }
            }
        }

        val midOffset = pagesSmall[pagesSmall.size / 2].startCharOffset
        val largerPrefs = defaultPrefs.copy(fontSizeSp = 24f, verticalMarginDp = 150)
        val pagesLarge = ChapterPaginator.paginate(chapter, largerPrefs, OledWarmColors, viewport, Typeface.SERIF)
        val restoredIndex = ChapterPaginator.findPageIndexForOffset(pagesLarge, midOffset)
        assertTrue(pagesLarge.size > pagesSmall.size)
        assertTrue(pagesLarge[restoredIndex].startCharOffset <= midOffset)
    }

    @Test
    fun hitTesterDetectsImageFootnoteAndWordTargets() {
        val chapter = ParsedChapter(
            spineIndex = 0,
            href = "ch1.xhtml",
            title = "Notes",
            blocks = listOf(
                BookBlock.Paragraph(
                    runs = listOf(
                        StyledRun("Ishmael"),
                        StyledRun(
                            text = "1",
                            superscript = true,
                            linkTarget = LinkTarget.Footnote("ch1.xhtml", "fn1"),
                        ),
                        StyledRun(" sailed outward."),
                    ),
                    firstAfterHeading = true,
                    startCharOffset = 0,
                ),
                BookBlock.ImageBlock(href = "images/ship.png", alt = "Whaling ship", startCharOffset = 25),
            ),
            footnotesById = mapOf("fn1" to "A maritime term."),
            totalChars = 26,
        )

        val prefs = LayoutPreferences()
        val pages = ChapterPaginator.paginate(chapter, prefs, OledWarmColors, viewport, Typeface.SERIF)
        val page = pages.first()
        val hMargin = prefs.horizontalMarginDp * viewport.density
        val vMargin = prefs.verticalMarginDp * viewport.density

        val img = page.elements.filterIsInstance<PageElement.ImageSlice>().first()
        val imgHit = PageHitTester.hitTest(
            page = page,
            xPx = hMargin + img.leftPx + img.widthPx / 2f,
            yPx = vMargin + img.topPx + img.heightPx / 2f,
            horizontalMarginPx = hMargin,
            verticalMarginPx = vMargin,
        )
        assertEquals(PageHitTester.HitResult.ImageHit("images/ship.png", "Whaling ship"), imgHit)

        val textSlice = page.elements.filterIsInstance<PageElement.TextSlice>().first()
        val wordHit = PageHitTester.hitTest(
            page = page,
            xPx = hMargin + 12f,
            yPx = vMargin + textSlice.topPx + textSlice.heightPx / 2f,
            horizontalMarginPx = hMargin,
            verticalMarginPx = vMargin,
        )
        assertTrue(wordHit is PageHitTester.HitResult.WordHit || wordHit is PageHitTester.HitResult.FootnoteHit)
    }

    @Test
    fun pageCacheEvictsOldestBeyondThreeEntriesAndLocationMapsRoundTrip() {
        val cache = ChapterPageCache(maxEntries = 3)
        val prefs = LayoutPreferences()
        repeat(4) { idx ->
            cache.put(
                ChapterPageCache.Key("book-1", idx, prefs, viewport),
                listOf(RenderedPage(idx, 0, 1, 0, 10, emptyList())),
            )
        }
        assertEquals(3, cache.size())
        assertNull(cache.get(ChapterPageCache.Key("book-1", 0, prefs, viewport)))

        val counts = listOf(1000, 2000, 1000)
        val pct = KoSyncLocationMapper.toPercentage(BookLocation(1, 1000), counts)
        assertEquals(0.5f, pct, 0.001f)

        val roundTrip = KoSyncLocationMapper.fromRemoteProgress("/body/DocFragment[2]/body/p[4]/text().10", pct, counts)
        assertEquals(1, roundTrip.chapterIndex)
        assertEquals(1000, roundTrip.charOffset)
    }

    @Test
    fun multiPageListHasMonotonicOffsetsAndEmptyLineTailReturnsNone() {
        val listItems = (1..80).map { idx ->
            listOf(StyledRun("List item number $idx with enough text to span across multiple pages cleanly."))
        }
        val chapter = ParsedChapter(
            spineIndex = 0,
            href = "list.xhtml",
            title = "List",
            blocks = listOf(
                BookBlock.Paragraph(
                    runs = listOf(
                        StyledRun("Hi"),
                        StyledRun(
                            text = "1",
                            superscript = true,
                            linkTarget = LinkTarget.Footnote("list.xhtml", "fn1"),
                        ),
                    ),
                    startCharOffset = 0,
                ),
                BookBlock.ListBlock(
                    items = listItems,
                    ordered = true,
                    startCharOffset = 4,
                ),
            ),
            footnotesById = mapOf("fn1" to "Short note"),
            totalChars = 6500,
        )
        val prefs = LayoutPreferences(fontSizeSp = 22f)
        val pages = ChapterPaginator.paginate(chapter, prefs, OledWarmColors, viewport, Typeface.SERIF)
        assertTrue("Expected multi-page list", pages.size >= 3)
        for (i in 1 until pages.size) {
            assertTrue(
                "Expected monotonic startCharOffset at page $i",
                pages[i].startCharOffset >= pages[i - 1].startCharOffset,
            )
        }
        val midOffset = pages[pages.size / 2].startCharOffset
        assertEquals(pages.size / 2, ChapterPaginator.findPageIndexForOffset(pages, midOffset))

        val firstPage = pages.first()
        val firstSlice = firstPage.elements.filterIsInstance<PageElement.TextSlice>().first()
        val hMargin = prefs.horizontalMarginDp * viewport.density
        val vMargin = prefs.verticalMarginDp * viewport.density
        val emptyTailHit = PageHitTester.hitTest(
            page = firstPage,
            xPx = viewport.widthPx - hMargin - 4f,
            yPx = vMargin + firstSlice.topPx + 10f,
            horizontalMarginPx = hMargin,
            verticalMarginPx = vMargin,
        )
        assertEquals(PageHitTester.HitResult.None, emptyTailHit)
    }

    @Test
    fun repaginatesAcrossPortraitLandscapeAndTabletViewportsPreservingLocation() {
        val sampleSentence = "Call me Ishmael. Some years ago—never mind how long precisely—having little or no money in my purse. "
        val blocks = buildList {
            add(BookBlock.Heading(1, listOf(StyledRun("Chapter 1")), startCharOffset = 0))
            var offset = 10
            repeat(180) { idx ->
                val text = sampleSentence.repeat(3)
                add(
                    BookBlock.Paragraph(
                        runs = listOf(StyledRun(text)),
                        firstAfterHeading = idx == 0,
                        startCharOffset = offset,
                    ),
                )
                offset += text.length + 1
            }
        }
        val chapter = ParsedChapter(
            spineIndex = 0,
            href = "ch1.xhtml",
            title = "Chapter 1",
            blocks = blocks,
            footnotesById = emptyMap(),
            totalChars = blocks.last().startCharOffset + 250,
        )
        val prefs = LayoutPreferences(fontSizeSp = 18f)
        val portrait = ViewportSpec(widthPx = 1080, heightPx = 2200, density = 2.625f, scaledDensity = 2.625f)
        val landscape = ViewportSpec(widthPx = 2200, heightPx = 920, density = 2.625f, scaledDensity = 2.625f)
        val tablet = ViewportSpec(widthPx = 1680, heightPx = 2200, density = 2.0f, scaledDensity = 2.0f)

        val portraitPages = ChapterPaginator.paginate(chapter, prefs, OledWarmColors, portrait, Typeface.SERIF)
        assertTrue("Expected multi-page portrait chapter", portraitPages.size >= 3)

        val savedLocation = BookLocation(
            chapterIndex = 0,
            charOffset = portraitPages[portraitPages.size / 2].startCharOffset,
        )

        val landscapePages = ChapterPaginator.paginate(chapter, prefs, OledWarmColors, landscape, Typeface.SERIF)
        assertTrue("Expected non-empty landscape pages", landscapePages.isNotEmpty())
        val landscapeIdx = ChapterPaginator.findPageIndexForOffset(landscapePages, savedLocation.charOffset)
        assertTrue(landscapePages[landscapeIdx].startCharOffset <= savedLocation.charOffset)

        val tabletPages = ChapterPaginator.paginate(chapter, prefs, OledWarmColors, tablet, Typeface.SERIF)
        assertTrue("Expected non-empty tablet pages", tabletPages.isNotEmpty())
        val tabletIdx = ChapterPaginator.findPageIndexForOffset(tabletPages, savedLocation.charOffset)
        assertTrue(tabletPages[tabletIdx].startCharOffset <= savedLocation.charOffset)
    }

    @Test
    fun emNormalizedLineSpacingMatchesTargetRatio() {
        val paint = TextPaint().apply {
            typeface = Typeface.SERIF
            textSize = 48f
        }
        val fm = paint.fontMetricsInt
        val naturalLinePx = (fm.descent - fm.ascent + fm.leading).coerceAtLeast(1)
        val multiplier = ChapterPaginator.computeNormalizedLineSpacingMultiplier(paint, 1.45f)
        val effectiveLinePx = naturalLinePx * multiplier
        assertEquals(48f * 1.45f, effectiveLinePx, 0.5f)
    }

    @Test
    fun orphanHeadingMovesToNextPage() {
        val fillerParagraph = "Call me Ishmael. Some years ago—never mind how long precisely. ".repeat(14)
        val chapter = ParsedChapter(
            spineIndex = 0,
            href = "ch1.xhtml",
            title = "Loomings",
            blocks = listOf(
                BookBlock.Paragraph(
                    runs = listOf(StyledRun(fillerParagraph)),
                    firstAfterHeading = true,
                    startCharOffset = 0,
                ),
                BookBlock.Heading(
                    level = 1,
                    runs = listOf(StyledRun("Chapter II")),
                    startCharOffset = fillerParagraph.length,
                ),
                BookBlock.Paragraph(
                    runs = listOf(StyledRun("Following prose after the heading.")),
                    firstAfterHeading = true,
                    startCharOffset = fillerParagraph.length + 10,
                ),
            ),
            footnotesById = emptyMap(),
            totalChars = fillerParagraph.length + 50,
        )

        val prefs = LayoutPreferences(fontSizeSp = 18f, lineSpacing = 1.45f)
        // Find a viewport height where the first paragraph fills ~90% of page 1 so a heading would be orphaned.
        val probeViewport = ViewportSpec(widthPx = 900, heightPx = 2400, density = 2.625f, scaledDensity = 2.625f)
        val probePages = ChapterPaginator.paginate(chapter, prefs, OledWarmColors, probeViewport, Typeface.SERIF)
        val firstParaSlice = probePages.first().elements.filterIsInstance<PageElement.TextSlice>().first()
        val vMarginPx = (prefs.verticalMarginDp * probeViewport.density).roundToInt()
        val tightHeight = (firstParaSlice.topPx + firstParaSlice.heightPx + 2 * vMarginPx + 60f).roundToInt()

        val tightViewport = probeViewport.copy(heightPx = tightHeight)
        val pages = ChapterPaginator.paginate(chapter, prefs, OledWarmColors, tightViewport, Typeface.SERIF)
        assertTrue("Expected heading + following paragraph to move onto page 2", pages.size >= 2)
        val page2Text = pages[1].elements.filterIsInstance<PageElement.TextSlice>()
            .joinToString(" ") { it.layout.text.toString() }
        assertTrue("Expected Chapter II on page 2", page2Text.contains("Chapter II"))
        assertTrue("Expected following prose on page 2", page2Text.contains("Following prose"))
    }

    @Test
    fun paginatesWithLanguageTagAndHyphenationModes() {
        val chapter = ParsedChapter(
            spineIndex = 0,
            href = "ch1.xhtml",
            title = "Capitol",
            blocks = listOf(
                BookBlock.Paragraph(
                    runs = listOf(StyledRun("Straordinariamente incomprensibile precipitevolissimevolmente.")),
                    firstAfterHeading = true,
                    startCharOffset = 0,
                ),
            ),
            footnotesById = emptyMap(),
            totalChars = 64,
        )
        val pagesOff = ChapterPaginator.paginate(
            chapter = chapter,
            layoutPrefs = LayoutPreferences(hyphenation = HyphenationMode.OFF),
            colors = OledWarmColors,
            viewport = viewport,
            typeface = Typeface.SERIF,
            languageTag = "it-IT",
        )
        val pagesFull = ChapterPaginator.paginate(
            chapter = chapter,
            layoutPrefs = LayoutPreferences(hyphenation = HyphenationMode.FULL),
            colors = OledWarmColors,
            viewport = viewport,
            typeface = Typeface.SERIF,
            languageTag = "it-IT",
        )
        assertTrue(pagesOff.isNotEmpty())
        assertTrue(pagesFull.isNotEmpty())
    }
}
