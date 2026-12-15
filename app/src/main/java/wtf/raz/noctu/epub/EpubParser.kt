package wtf.raz.noctu.epub

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

/** Pure-Kotlin EPUB 2 & 3 parser backed by Jsoup (zero WebView dependencies). */
object EpubParser {
    private val FONT_OBFUSCATION_ALGORITHMS = setOf(
        "http://www.idpf.org/2008/embedding",
        "http://ns.adobe.com/pdf/enc#RC",
    )

    fun parseBook(archive: EpubArchive): EpubBook {
        checkEncryption(archive)

        val containerXml = archive.readText("META-INF/container.xml")
            ?: throw InvalidEpubException("Missing META-INF/container.xml")
        val containerDoc = Jsoup.parse(containerXml, "", Parser.xmlParser())
        val opfPath = containerDoc.selectFirst("rootfile[full-path]")?.attr("full-path")?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw InvalidEpubException("Missing OPF rootfile path in container.xml")

        val opfXml = archive.readText(opfPath)
            ?: throw InvalidEpubException("Missing OPF package document at $opfPath")
        val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())

        val layoutMeta = opfDoc.select("meta[property=rendition:layout]")
            .firstOrNull()?.text()?.trim()?.lowercase()
        if (layoutMeta == "pre-paginated") {
            throw FixedLayoutUnsupportedException()
        }

        val manifestById = HashMap<String, ManifestItem>()
        for (el in opfDoc.select("manifest > item")) {
            val id = el.attr("id").trim()
            val href = el.attr("href").trim()
            val mediaType = el.attr("media-type").trim()
            val properties = el.attr("properties").trim().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }.toSet()
            if (id.isNotEmpty() && href.isNotEmpty()) {
                manifestById[id] = ManifestItem(
                    id = id,
                    resolvedHref = EpubPathUtils.resolveRelative(opfPath, href),
                    mediaType = mediaType,
                    properties = properties,
                )
            }
        }

        val title = opfDoc.selectFirst("metadata > *[name=title], metadata > dc\\:title, metadata > title")
            ?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Untitled Book"

        val authors = opfDoc.select("metadata > dc\\:creator, metadata > creator")
            .mapNotNull { it.text().trim().takeIf(String::isNotEmpty) }

        val language = opfDoc.selectFirst("metadata > dc\\:language, metadata > language")
            ?.text()?.trim()?.takeIf { it.isNotEmpty() }

        val description = opfDoc.selectFirst("metadata > dc\\:description, metadata > description")
            ?.text()?.trim()?.takeIf { it.isNotEmpty() }

        val coverItem = manifestById.values.firstOrNull { "cover-image" in it.properties }
            ?: opfDoc.selectFirst("metadata > meta[name=cover]")?.attr("content")?.trim()
                ?.let { manifestById[it] }

        val (series, seriesIndex) = parseSeriesMetadata(opfDoc)

        val spine = opfDoc.select("spine > itemref").mapNotNull { ref ->
            val idref = ref.attr("idref").trim()
            val item = manifestById[idref] ?: return@mapNotNull null
            val linear = ref.attr("linear").trim().lowercase() != "no"
            SpineItem(
                id = item.id,
                href = item.resolvedHref,
                mediaType = item.mediaType,
                linear = linear,
            )
        }

        if (spine.isEmpty()) {
            throw InvalidEpubException("EPUB spine contains no readable chapters")
        }

        val toc = parseToc(archive, opfDoc, manifestById, spine)

        return EpubBook(
            metadata = EpubMetadata(
                title = title,
                authors = authors,
                language = language,
                description = description,
                coverHref = coverItem?.resolvedHref,
                series = series,
                seriesIndex = seriesIndex,
            ),
            spine = spine,
            toc = toc,
            opfPath = opfPath,
        )
    }

    private fun parseSeriesMetadata(opfDoc: Document): Pair<String?, Float?> {
        val calibreSeries = opfDoc.selectFirst("metadata > meta[name=calibre:series]")
            ?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
        val calibreIndex = opfDoc.selectFirst("metadata > meta[name=calibre:series_index]")
            ?.attr("content")?.trim()?.toFloatOrNull()
        if (calibreSeries != null) {
            return calibreSeries to calibreIndex
        }

        val collectionEl = opfDoc.selectFirst("metadata > meta[property=belongs-to-collection]")
        val epub3Series = collectionEl?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: return null to null
        val collectionId = collectionEl.id().trim().takeIf { it.isNotEmpty() }
        val posEls = opfDoc.select("metadata > meta[property=group-position]")
        val matchingPos = if (collectionId != null) {
            posEls.firstOrNull { it.attr("refines").trim().removePrefix("#") == collectionId }
                ?: posEls.firstOrNull()
        } else {
            posEls.firstOrNull()
        }
        val epub3Index = matchingPos?.text()?.trim()?.toFloatOrNull()
        return epub3Series to epub3Index
    }

    fun parseChapter(
        archive: EpubArchive,
        spineItem: SpineItem,
        spineIndex: Int,
    ): ParsedChapter {
        val rawHtml = archive.readText(spineItem.href)
            ?: throw InvalidEpubException("Missing chapter at ${spineItem.href}")
        val doc = Jsoup.parse(rawHtml, "", Parser.htmlParser())
        val body = doc.body() ?: return ParsedChapter(spineIndex, spineItem.href, null, emptyList(), emptyMap(), 0)

        val footnotesById = LinkedHashMap<String, String>()
        collectFootnotes(body, footnotesById)

        val rawBlocks = ArrayList<BookBlock>()
        val state = ParseState()
        for (child in body.children()) {
            extractBlocks(child, body, spineItem.href, rawBlocks, footnotesById, state)
        }

        // Assign deterministic character offsets across blocks.
        var offset = 0
        val blocks = rawBlocks.map { block ->
            val blockWithOffset = block.withStartCharOffset(offset)
            offset += block.charLength()
            blockWithOffset
        }

        val chapterTitle = blocks.filterIsInstance<BookBlock.Heading>().firstOrNull()
            ?.runs?.joinToString("") { it.text }?.trim()?.takeIf { it.isNotEmpty() }
            ?: doc.title().trim().takeIf { it.isNotEmpty() }

        return ParsedChapter(
            spineIndex = spineIndex,
            href = spineItem.href,
            title = chapterTitle,
            blocks = blocks,
            footnotesById = footnotesById,
            totalChars = offset,
        )
    }

    fun estimateChapterCharLengths(archive: EpubArchive, spine: List<SpineItem>): List<Int> =
        spine.map { item ->
            val raw = archive.readText(item.href) ?: return@map 1
            Jsoup.parse(raw, "", Parser.htmlParser()).body()?.text()?.length?.coerceAtLeast(1) ?: 1
        }

    private fun checkEncryption(archive: EpubArchive) {
        val encXml = archive.readText("META-INF/encryption.xml") ?: return
        val encDoc = Jsoup.parse(encXml, "", Parser.xmlParser())
        for (method in encDoc.select("EncryptionMethod[Algorithm]")) {
            val algo = method.attr("Algorithm").trim()
            if (algo.isNotEmpty() && algo !in FONT_OBFUSCATION_ALGORITHMS) {
                throw DrmProtectedException()
            }
        }
    }

    private fun parseToc(
        archive: EpubArchive,
        opfDoc: Document,
        manifestById: Map<String, ManifestItem>,
        spine: List<SpineItem>,
    ): List<TocEntry> {
        val navItem = manifestById.values.firstOrNull { "nav" in it.properties }
        if (navItem != null) {
            val navHtml = archive.readText(navItem.resolvedHref)
            if (navHtml != null) {
                val navEntries = parseNavToc(navHtml, navItem.resolvedHref)
                if (navEntries.isNotEmpty()) return navEntries
            }
        }

        val tocId = opfDoc.selectFirst("spine")?.attr("toc")?.trim()
        val ncxItem = tocId?.let { manifestById[it] }
            ?: manifestById.values.firstOrNull { it.mediaType == "application/x-dtbncx+xml" }
        if (ncxItem != null) {
            val ncxXml = archive.readText(ncxItem.resolvedHref)
            if (ncxXml != null) {
                val ncxEntries = parseNcxToc(ncxXml, ncxItem.resolvedHref)
                if (ncxEntries.isNotEmpty()) return ncxEntries
            }
        }

        return spine.mapIndexed { idx, item ->
            TocEntry(
                title = "Section ${idx + 1}",
                href = item.href,
                fragmentId = null,
                level = 0,
            )
        }
    }

    private fun parseNavToc(navHtml: String, navHref: String): List<TocEntry> {
        val doc = Jsoup.parse(navHtml, "", Parser.htmlParser())
        val navEl = doc.select("nav").firstOrNull { nav ->
            val epubType = nav.attr("epub:type").lowercase()
            val role = nav.attr("role").lowercase()
            "toc" in epubType || role == "doc-toc"
        } ?: doc.selectFirst("nav") ?: return emptyList()

        val rootList = navEl.selectFirst("ol, ul") ?: return emptyList()
        val result = ArrayList<TocEntry>()
        collectNavList(rootList, navHref, level = 0, out = result)
        return result
    }

    private fun collectNavList(listEl: Element, baseHref: String, level: Int, out: MutableList<TocEntry>) {
        for (li in listEl.children()) {
            if (li.tagName().lowercase() != "li") continue
            val anchor = li.children().firstOrNull { it.tagName().lowercase() == "a" }
                ?: li.selectFirst("> span + a, > a")
            if (anchor != null) {
                val title = anchor.text().trim()
                val rawHref = anchor.attr("href").trim()
                if (title.isNotEmpty() && rawHref.isNotEmpty()) {
                    out.add(
                        TocEntry(
                            title = title,
                            href = EpubPathUtils.resolveRelative(baseHref, rawHref),
                            fragmentId = EpubPathUtils.extractFragment(rawHref),
                            level = level,
                        ),
                    )
                }
            }
            for (subList in li.children()) {
                val tag = subList.tagName().lowercase()
                if (tag == "ol" || tag == "ul") {
                    collectNavList(subList, baseHref, level + 1, out)
                }
            }
        }
    }

    private fun parseNcxToc(ncxXml: String, ncxHref: String): List<TocEntry> {
        val doc = Jsoup.parse(ncxXml, "", Parser.xmlParser())
        val navMap = doc.selectFirst("navMap") ?: return emptyList()
        val result = ArrayList<TocEntry>()
        for (child in navMap.children()) {
            if (child.tagName().equals("navPoint", ignoreCase = true)) {
                collectNcxPoint(child, ncxHref, level = 0, out = result)
            }
        }
        return result
    }

    private fun collectNcxPoint(point: Element, baseHref: String, level: Int, out: MutableList<TocEntry>) {
        val label = point.children().firstOrNull { it.tagName().equals("navLabel", ignoreCase = true) }
            ?.selectFirst("text")?.text()?.trim()
        val src = point.children().firstOrNull { it.tagName().equals("content", ignoreCase = true) }
            ?.attr("src")?.trim()

        if (!label.isNullOrEmpty() && !src.isNullOrEmpty()) {
            out.add(
                TocEntry(
                    title = label,
                    href = EpubPathUtils.resolveRelative(baseHref, src),
                    fragmentId = EpubPathUtils.extractFragment(src),
                    level = level,
                ),
            )
        }

        for (child in point.children()) {
            if (child.tagName().equals("navPoint", ignoreCase = true)) {
                collectNcxPoint(child, baseHref, level + 1, out)
            }
        }
    }

    private fun collectFootnotes(body: Element, out: MutableMap<String, String>) {
        for (el in body.select("[id]")) {
            val id = el.id().trim()
            if (id.isEmpty()) continue
            val epubType = el.attr("epub:type").lowercase()
            val role = el.attr("role").lowercase()
            val isExplicitFootnote =
                "footnote" in epubType ||
                    "endnote" in epubType ||
                    "rearnote" in epubType ||
                    role == "doc-footnote" ||
                    role == "doc-endnote" ||
                    el.tagName().equals("aside", ignoreCase = true)
            val text = el.text().trim()
            if (text.isNotEmpty() && (isExplicitFootnote || id.startsWith("fn", true) || id.startsWith("note", true))) {
                out[id] = text
            }
        }
    }

    private class ParseState(var lastWasHeading: Boolean = false)

    private fun extractBlocks(
        element: Element,
        body: Element,
        chapterHref: String,
        out: MutableList<BookBlock>,
        footnotesById: MutableMap<String, String>,
        state: ParseState,
    ) {
        val tag = element.tagName().lowercase()
        val id = element.id().trim().takeIf { it.isNotEmpty() }

        // Skip hidden inline <aside epub:type="footnote"> so footnotes pop up cleanly on tap.
        val epubType = element.attr("epub:type").lowercase()
        if (tag == "aside" && ("footnote" in epubType || "endnote" in epubType)) {
            if (id != null && id !in footnotesById) {
                element.text().trim().takeIf { it.isNotEmpty() }?.let { footnotesById[id] = it }
            }
            return
        }

        when (tag) {
            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                val runs = collectRuns(element, chapterHref)
                if (runs.isNotEmpty()) {
                    out.add(
                        BookBlock.Heading(
                            level = tag.drop(1).toInt(),
                            runs = runs,
                            htmlId = id,
                            domPath = buildDomPath(body, element),
                            textAnchors = collectTextAnchors(element, body),
                        ),
                    )
                    state.lastWasHeading = true
                }
            }

            "p" -> {
                val childImages = element.select("> img, > a > img, > svg image")
                if (childImages.isNotEmpty() && element.text().isBlank()) {
                    childImages.forEach { img ->
                        extractImage(img, body, chapterHref, id)?.let(out::add)
                    }
                } else {
                    val runs = collectRuns(element, chapterHref)
                    if (runs.isNotEmpty()) {
                        out.add(
                            BookBlock.Paragraph(
                                runs = runs,
                                firstAfterHeading = state.lastWasHeading,
                                htmlId = id,
                                domPath = buildDomPath(body, element),
                                textAnchors = collectTextAnchors(element, body),
                            ),
                        )
                        state.lastWasHeading = false
                    }
                }
            }

            "blockquote" -> {
                val runs = collectRuns(element, chapterHref)
                if (runs.isNotEmpty()) {
                    out.add(
                        BookBlock.Blockquote(
                            runs = runs,
                            htmlId = id,
                            domPath = buildDomPath(body, element),
                            textAnchors = collectTextAnchors(element, body),
                        ),
                    )
                    state.lastWasHeading = false
                }
            }

            "ul", "ol" -> {
                val items = ArrayList<List<StyledRun>>()
                val anchors = ArrayList<DomTextAnchor>()
                var itemOffset = 0
                for (li in element.children()) {
                    if (!li.tagName().equals("li", ignoreCase = true)) continue
                    val runs = collectRuns(li, chapterHref).takeIf { it.isNotEmpty() } ?: continue
                    items.add(runs)
                    anchors.addAll(collectTextAnchors(li, body, initialOffset = itemOffset))
                    itemOffset += runs.sumOf { it.text.length } + 1
                }
                if (items.isNotEmpty()) {
                    out.add(
                        BookBlock.ListBlock(
                            items = items,
                            ordered = tag == "ol",
                            htmlId = id,
                            domPath = buildDomPath(body, element),
                            textAnchors = anchors,
                        ),
                    )
                    state.lastWasHeading = false
                }
            }

            "img" -> {
                extractImage(element, body, chapterHref, id)?.let {
                    out.add(it)
                    state.lastWasHeading = false
                }
            }

            "svg" -> {
                val svgImg = element.selectFirst("image")
                if (svgImg != null) {
                    extractImage(svgImg, body, chapterHref, id)?.let {
                        out.add(it)
                        state.lastWasHeading = false
                    }
                }
            }

            "table" -> {
                val rows = element.select("tr").mapNotNull { tr ->
                    val cells = tr.select("th, td").map { it.text().trim() }
                    cells.takeIf { it.isNotEmpty() }
                }
                if (rows.isNotEmpty()) {
                    out.add(
                        BookBlock.SimpleTable(
                            rows = rows,
                            htmlId = id,
                            domPath = buildDomPath(body, element),
                        ),
                    )
                    state.lastWasHeading = false
                }
            }

            "hr" -> {
                out.add(BookBlock.HorizontalRule(htmlId = id, domPath = buildDomPath(body, element)))
                state.lastWasHeading = false
            }

            "script", "style", "head", "nav" -> Unit

            else -> {
                val hasBlockChildren = element.children().any { it.tagName().lowercase() in BLOCK_CONTAINERS }
                if (hasBlockChildren) {
                    val startSize = out.size
                    for (child in element.children()) {
                        extractBlocks(child, body, chapterHref, out, footnotesById, state)
                    }
                    if (id != null && out.size > startSize && out[startSize].htmlId == null) {
                        out[startSize] = out[startSize].withHtmlId(id)
                    }
                } else {
                    val runs = collectRuns(element, chapterHref)
                    if (runs.isNotEmpty()) {
                        out.add(
                            BookBlock.Paragraph(
                                runs = runs,
                                firstAfterHeading = state.lastWasHeading,
                                htmlId = id,
                                domPath = buildDomPath(body, element),
                                textAnchors = collectTextAnchors(element, body),
                            ),
                        )
                        state.lastWasHeading = false
                    }
                }
            }
        }
    }

    private fun extractImage(img: Element, body: Element, chapterHref: String, fallbackId: String?): BookBlock.ImageBlock? {
        val rawSrc = img.attr("src").ifBlank { img.attr("xlink:href") }.ifBlank { img.attr("href") }.trim()
        if (rawSrc.isEmpty() || rawSrc.startsWith("data:", ignoreCase = true)) return null
        val resolved = EpubPathUtils.resolveRelative(chapterHref, rawSrc)
        val alt = img.attr("alt").trim()
        val id = img.id().trim().takeIf { it.isNotEmpty() } ?: fallbackId
        return BookBlock.ImageBlock(
            href = resolved,
            alt = alt,
            htmlId = id,
            domPath = buildDomPath(body, img),
        )
    }

    private class TextAnchorState(var offset: Int, var seenNonEmpty: Boolean = false)

    private fun collectTextAnchors(root: Element, body: Element, initialOffset: Int = 0): List<DomTextAnchor> {
        val anchors = ArrayList<DomTextAnchor>()
        val state = TextAnchorState(offset = initialOffset)
        walkTextAnchors(root, body, anchors, state)
        return anchors
    }

    private fun walkTextAnchors(
        node: Node,
        body: Element,
        out: MutableList<DomTextAnchor>,
        state: TextAnchorState,
    ) {
        when (node) {
            is TextNode -> {
                val normalized = normalizeWhitespace(node.wholeText)
                if (normalized.isEmpty()) return
                val effective = if (!state.seenNonEmpty) normalized.trimStart() else normalized
                if (effective.isEmpty()) return
                state.seenNonEmpty = true
                val path = buildDomPath(body, node)
                if (path != null) {
                    out.add(
                        DomTextAnchor(
                            startOffsetInBlock = state.offset,
                            textLength = effective.length,
                            domPath = path,
                        ),
                    )
                }
                state.offset += effective.length
            }

            is Element -> {
                val tag = node.tagName().lowercase()
                if (tag == "img") return
                if (tag == "br") {
                    state.offset += 1
                    return
                }
                for (child in node.childNodes()) {
                    walkTextAnchors(child, body, out, state)
                }
            }
        }
    }

    /** Builds a CREngine-style DOM path relative to `<body>` (e.g. `section/div/p[5]/text()`). */
    private fun buildDomPath(body: Element, node: Node): String? {
        val segments = ArrayList<String>()
        var current: Node? = node
        while (current != null && current !== body) {
            when (current) {
                is Element -> {
                    val tag = current.tagName().lowercase()
                    val parentEl = current.parent() as? Element
                    val sameTagSiblings = parentEl?.children()?.filter { it.tagName().lowercase() == tag }.orEmpty()
                    val segment = if (sameTagSiblings.size <= 1) {
                        tag
                    } else {
                        val index = sameTagSiblings.indexOfFirst { it === current } + 1
                        if (index <= 0) return null
                        "$tag[$index]"
                    }
                    segments.add(segment)
                }

                is TextNode -> {
                    val parentEl = current.parent() as? Element
                    val nonBlankTextSiblings = parentEl?.textNodes()
                        ?.filter { normalizeWhitespace(it.wholeText).isNotBlank() }
                        .orEmpty()
                    val segment = if (nonBlankTextSiblings.size <= 1) {
                        "text()"
                    } else {
                        val index = nonBlankTextSiblings.indexOfFirst { it === current } + 1
                        if (index <= 0) return null
                        "text()[$index]"
                    }
                    segments.add(segment)
                }

                else -> return null
            }
            current = current.parent()
        }
        if (current !== body || segments.isEmpty()) return null
        return segments.asReversed().joinToString("/")
    }

    private data class InlineStyle(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val monospace: Boolean = false,
        val superscript: Boolean = false,
        val linkTarget: LinkTarget? = null,
    )

    private fun collectRuns(root: Element, chapterHref: String): List<StyledRun> {
        val runs = ArrayList<StyledRun>()
        walkInline(root, chapterHref, InlineStyle(), runs)
        return mergeAdjacentRuns(runs)
    }

    private fun walkInline(
        node: Node,
        chapterHref: String,
        style: InlineStyle,
        out: MutableList<StyledRun>,
    ) {
        when (node) {
            is TextNode -> {
                val normalized = normalizeWhitespace(node.wholeText)
                if (normalized.isNotEmpty()) {
                    out.add(
                        StyledRun(
                            text = normalized,
                            bold = style.bold,
                            italic = style.italic,
                            monospace = style.monospace,
                            superscript = style.superscript,
                            linkTarget = style.linkTarget,
                        ),
                    )
                }
            }

            is Element -> {
                val tag = node.tagName().lowercase()
                if (tag == "br") {
                    out.add(StyledRun(text = "\n", bold = style.bold, italic = style.italic))
                    return
                }
                if (tag == "img") return

                val nextStyle = when (tag) {
                    "b", "strong" -> style.copy(bold = true)
                    "i", "em", "cite", "dfn" -> style.copy(italic = true)
                    "code", "tt", "kbd", "samp", "pre" -> style.copy(monospace = true)
                    "sup" -> style.copy(superscript = true)
                    "a" -> {
                        val rawHref = node.attr("href").trim()
                        val target = classifyLink(node, rawHref, chapterHref)
                        style.copy(linkTarget = target)
                    }
                    else -> style
                }

                for (child in node.childNodes()) {
                    walkInline(child, chapterHref, nextStyle, out)
                }
            }
        }
    }

    private fun classifyLink(anchor: Element, rawHref: String, chapterHref: String): LinkTarget? {
        if (rawHref.isEmpty() ||
            rawHref.startsWith("http://", ignoreCase = true) ||
            rawHref.startsWith("https://", ignoreCase = true) ||
            rawHref.startsWith("mailto:", ignoreCase = true)
        ) {
            return null
        }

        val resolvedHref = EpubPathUtils.resolveRelative(chapterHref, rawHref)
        val fragment = EpubPathUtils.extractFragment(rawHref)
        val epubType = anchor.attr("epub:type").lowercase()
        val role = anchor.attr("role").lowercase()
        val parentIsSup = anchor.parent()?.tagName().equals("sup", ignoreCase = true)
        val fragmentLooksLikeNote = fragment != null && (
            fragment.startsWith("fn", ignoreCase = true) ||
                fragment.startsWith("note", ignoreCase = true) ||
                fragment.startsWith("endnote", ignoreCase = true)
            )

        val isFootnote = "noteref" in epubType ||
            role == "doc-noteref" ||
            (fragment != null && (parentIsSup || fragmentLooksLikeNote))

        return if (isFootnote && fragment != null) {
            LinkTarget.Footnote(href = resolvedHref, fragmentId = fragment)
        } else {
            LinkTarget.Internal(href = resolvedHref, fragmentId = fragment)
        }
    }

    private fun mergeAdjacentRuns(runs: List<StyledRun>): List<StyledRun> {
        if (runs.isEmpty()) return emptyList()
        val merged = ArrayList<StyledRun>(runs.size)
        for (run in runs) {
            val last = merged.lastOrNull()
            if (last != null &&
                last.bold == run.bold &&
                last.italic == run.italic &&
                last.monospace == run.monospace &&
                last.superscript == run.superscript &&
                last.linkTarget == run.linkTarget
            ) {
                merged[merged.lastIndex] = last.copy(text = last.text + run.text)
            } else {
                merged.add(run)
            }
        }
        // Trim leading/trailing whitespace across block edges, even if edge runs become empty.
        while (merged.isNotEmpty()) {
            val trimmed = merged[0].text.trimStart()
            if (trimmed.isEmpty()) {
                merged.removeAt(0)
            } else {
                merged[0] = merged[0].copy(text = trimmed)
                break
            }
        }
        while (merged.isNotEmpty()) {
            val lastIdx = merged.lastIndex
            val trimmed = merged[lastIdx].text.trimEnd()
            if (trimmed.isEmpty()) {
                merged.removeAt(lastIdx)
            } else {
                merged[lastIdx] = merged[lastIdx].copy(text = trimmed)
                break
            }
        }
        return merged.filter { it.text.isNotEmpty() }
    }

    private fun normalizeWhitespace(raw: String): String =
        raw.replace(WHITESPACE_REGEX, " ")

    private fun BookBlock.withStartCharOffset(offset: Int): BookBlock = when (this) {
        is BookBlock.Heading -> copy(startCharOffset = offset)
        is BookBlock.Paragraph -> copy(startCharOffset = offset)
        is BookBlock.Blockquote -> copy(startCharOffset = offset)
        is BookBlock.ListBlock -> copy(startCharOffset = offset)
        is BookBlock.ImageBlock -> copy(startCharOffset = offset)
        is BookBlock.SimpleTable -> copy(startCharOffset = offset)
        is BookBlock.HorizontalRule -> copy(startCharOffset = offset)
    }

    private fun BookBlock.withHtmlId(id: String): BookBlock = when (this) {
        is BookBlock.Heading -> copy(htmlId = id)
        is BookBlock.Paragraph -> copy(htmlId = id)
        is BookBlock.Blockquote -> copy(htmlId = id)
        is BookBlock.ListBlock -> copy(htmlId = id)
        is BookBlock.ImageBlock -> copy(htmlId = id)
        is BookBlock.SimpleTable -> copy(htmlId = id)
        is BookBlock.HorizontalRule -> copy(htmlId = id)
    }

    private fun BookBlock.charLength(): Int = when (this) {
        is BookBlock.Heading -> runs.sumOf { it.text.length } + 1
        is BookBlock.Paragraph -> runs.sumOf { it.text.length } + 1
        is BookBlock.Blockquote -> runs.sumOf { it.text.length } + 1
        is BookBlock.ListBlock -> items.sumOf { item -> item.sumOf { it.text.length } + 1 }
        is BookBlock.ImageBlock -> 1
        is BookBlock.SimpleTable -> rows.sumOf { row -> row.sumOf { it.length + 1 } + 1 }
        is BookBlock.HorizontalRule -> 1
    }

    private data class ManifestItem(
        val id: String,
        val resolvedHref: String,
        val mediaType: String,
        val properties: Set<String>,
    )

    private val WHITESPACE_REGEX = Regex("\\s+")
    private val BLOCK_CONTAINERS = setOf(
        "p", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "ul", "ol", "table", "img", "svg", "pre", "hr", "div", "section", "article", "aside", "figure",
    )
}
