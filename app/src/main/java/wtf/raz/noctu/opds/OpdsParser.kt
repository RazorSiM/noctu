package wtf.raz.noctu.opds

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.IOException
import java.net.URI
import java.net.URLEncoder

/** Auto-detecting OPDS 1.2 (Atom XML) and OPDS 2.0 (JSON) feed parser. */
object OpdsParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(
        body: String,
        baseUrl: String,
        contentType: String? = null,
    ): OpdsFeed {
        val trimmed = body.trimStart()
        val isJson = contentType?.contains("json", ignoreCase = true) == true || trimmed.startsWith("{")
        if (!isJson &&
            contentType?.contains("text/html", ignoreCase = true) == true &&
            !trimmed.contains("<feed", ignoreCase = true)
        ) {
            throw IOException("Server returned HTML instead of an OPDS feed — check the OPDS endpoint URL")
        }
        return if (isJson) parseOpds2Json(trimmed, baseUrl) else parseOpds1Atom(body, baseUrl)
    }

    fun buildSearchUrl(template: String, query: String): String {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return if (template.contains("{searchTerms}")) {
            template.replace("{searchTerms}", encoded)
        } else {
            val sep = if ('?' in template) '&' else '?'
            "$template${sep}query=$encoded"
        }
    }

    fun extractOpenSearchTemplate(xml: String, baseUrl: String): String? {
        val doc = Jsoup.parse(xml, baseUrl, Parser.xmlParser())
        val urlEl = doc.select("Url[template]").firstOrNull {
            val type = it.attr("type").lowercase()
            type.isEmpty() || "atom" in type || "opds" in type
        } ?: doc.selectFirst("Url[template]") ?: return null
        val firstPage = urlEl.attr("pageOffset").toIntOrNull() ?: 1
        val rawTemplate = urlEl.attr("template").trim().takeIf { it.isNotEmpty() } ?: return null
        val template = rawTemplate
            .replace("{startPage}", firstPage.toString())
            .replace("{startPage?}", firstPage.toString())
        return resolveUrl(baseUrl, template)
    }

    private fun parseOpds1Atom(xml: String, baseUrl: String): OpdsFeed {
        val doc = Jsoup.parse(xml, baseUrl, Parser.xmlParser())
        val feedEl = doc.selectFirst("feed")
            ?: doc.allElements.firstOrNull {
                it.tagName().equals("feed", true) || it.tagName().endsWith(":feed", true)
            }
            ?: throw IOException("Response is not a valid OPDS Atom feed")

        val title = feedEl.children()
            .firstOrNull { it.tagName().equals("title", true) || it.tagName().endsWith(":title", true) }
            ?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: "OPDS Catalog"

        val feedLinks = feedEl.children()
            .filter { it.tagName().equals("link", true) || it.tagName().endsWith(":link", true) }
        val nextUrl = feedLinks.firstOrNull { it.attr("rel").equals("next", true) }
            ?.attr("href")?.trim()?.takeIf { it.isNotEmpty() }?.let { resolveUrl(baseUrl, it) }
        val searchUrl = feedLinks.firstOrNull { it.attr("rel").equals("search", true) }
            ?.attr("href")?.trim()?.takeIf { it.isNotEmpty() }?.let { resolveUrl(baseUrl, it) }

        val navLinks = ArrayList<OpdsNavLink>()
        val entries = ArrayList<OpdsBookEntry>()

        val entryElements = feedEl.children().filter {
            it.tagName().equals("entry", true) || it.tagName().endsWith(":entry", true)
        }
        for (entry in entryElements) {
            val entryTitle = entry.selectFirst("title")?.text()?.trim().orEmpty().ifBlank { "Untitled" }
            val links = entry.select("link")
            val epubLink = links.firstOrNull { link ->
                val type = link.attr("type").lowercase()
                val rel = link.attr("rel").lowercase()
                val href = link.attr("href").lowercase()
                type.startsWith("application/epub+zip") ||
                    ("acquisition" in rel && ("epub" in type || href.endsWith(".epub")))
            }

            if (epubLink != null) {
                val downloadHref = resolveUrl(baseUrl, epubLink.attr("href").trim())
                val author = entry.select("author > name").joinToString(", ") { it.text().trim() }
                    .ifBlank { "Unknown author" }
                val summary = entry.selectFirst("summary, content")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                val language = entry.selectFirst("dc\\:language, dcterms\\:language, language")
                    ?.text()?.trim()?.takeIf { it.isNotEmpty() }
                val publisher = entry.selectFirst("dc\\:publisher, dcterms\\:publisher, publisher")
                    ?.text()?.trim()?.takeIf { it.isNotEmpty() }
                val published = entry.selectFirst("published, dc\\:issued, dcterms\\:issued, updated")
                    ?.text()?.trim()?.take(10)?.takeIf { it.isNotEmpty() }
                val coverHref = links.firstOrNull {
                    val rel = it.attr("rel").lowercase()
                    "image" in rel || "cover" in rel
                }?.attr("href")?.trim()?.takeIf { it.isNotEmpty() }?.let { resolveUrl(baseUrl, it) }
                val lengthBytes = epubLink.attr("length").trim().toLongOrNull()
                val entryId = entry.selectFirst("id")?.text()?.trim().orEmpty().ifBlank { downloadHref }
                val seriesName = entry.selectFirst("calibre\\:series, meta[name=calibre:series]")
                    ?.let { el -> el.attr("content").ifBlank { el.text() }.trim() }
                    ?.takeIf { it.isNotEmpty() }
                val seriesIdx = entry.selectFirst("calibre\\:series_index, meta[name=calibre:series_index]")
                    ?.let { el -> el.attr("content").ifBlank { el.text() }.trim() }
                    ?.toFloatOrNull()

                entries.add(
                    OpdsBookEntry(
                        id = entryId,
                        title = entryTitle,
                        author = author,
                        summary = summary,
                        language = language,
                        publisher = publisher,
                        published = published,
                        coverUrl = coverHref,
                        epubDownloadUrl = downloadHref,
                        fileSizeLabel = lengthBytes?.let(::formatSize),
                        series = seriesName,
                        seriesIndex = seriesIdx,
                    ),
                )
            } else {
                val navLink = links.firstOrNull { link ->
                    val type = link.attr("type").lowercase()
                    val rel = link.attr("rel").lowercase()
                    val href = link.attr("href").trim()
                    if (href.isEmpty()) {
                        false
                    } else {
                        "atom+xml" in type ||
                            "opds" in type ||
                            "json" in type ||
                            "subsection" in rel ||
                            "sort" in rel ||
                            "start" in rel ||
                            "crawlable" in rel ||
                            (type.isEmpty() && "image" !in rel && "thumbnail" !in rel && "acquisition" !in rel)
                    }
                }

                val href = navLink?.attr("href")?.trim()?.takeIf { it.isNotEmpty() }
                if (href != null) {
                    navLinks.add(
                        OpdsNavLink(
                            title = entryTitle,
                            href = resolveUrl(baseUrl, href),
                            count = navLink.attr("thr:count").toIntOrNull(),
                        ),
                    )
                }
            }
        }

        return OpdsFeed(
            title = title,
            protocolVersion = "OPDS 1.2",
            navigationLinks = navLinks,
            entries = entries,
            nextPageUrl = nextUrl,
            searchUrl = searchUrl,
        )
    }

    private fun parseOpds2Json(raw: String, baseUrl: String): OpdsFeed {
        val root = json.parseToJsonElement(raw).jsonObject
        val metadata = root["metadata"] as? JsonObject
        val title = metadata?.stringField("title") ?: "OPDS Catalog"

        val topLinks = (root["links"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val nextUrl = findJsonLinkHref(topLinks, "next")?.let { resolveUrl(baseUrl, it) }
        val searchUrl = findJsonLinkHref(topLinks, "search")?.let { resolveUrl(baseUrl, it) }

        val navLinks = ArrayList<OpdsNavLink>()
        val entries = ArrayList<OpdsBookEntry>()

        (root["navigation"] as? JsonArray).orEmpty().forEach { item ->
            parseOpds2NavItem(item as? JsonObject, baseUrl)?.let(navLinks::add)
        }
        (root["publications"] as? JsonArray).orEmpty().forEach { item ->
            parseOpds2Publication(item as? JsonObject, baseUrl)?.let(entries::add)
        }

        (root["groups"] as? JsonArray).orEmpty().forEach { groupEl ->
            val group = groupEl as? JsonObject ?: return@forEach
            val groupMeta = group["metadata"] as? JsonObject
            val groupTitle = groupMeta?.stringField("title")
            val groupLinks = (group["links"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val groupHref = findJsonLinkHref(groupLinks, "self")
                ?: groupLinks.firstOrNull()?.stringField("href")
            if (!groupTitle.isNullOrBlank() && !groupHref.isNullOrBlank()) {
                navLinks.add(OpdsNavLink(title = groupTitle, href = resolveUrl(baseUrl, groupHref)))
            }
            (group["navigation"] as? JsonArray).orEmpty().forEach { item ->
                parseOpds2NavItem(item as? JsonObject, baseUrl)?.let(navLinks::add)
            }
            (group["publications"] as? JsonArray).orEmpty().forEach { item ->
                parseOpds2Publication(item as? JsonObject, baseUrl)?.let(entries::add)
            }
        }

        return OpdsFeed(
            title = title,
            protocolVersion = "OPDS 2.0",
            navigationLinks = navLinks,
            entries = entries,
            nextPageUrl = nextUrl,
            searchUrl = searchUrl,
        )
    }

    private fun parseOpds2NavItem(obj: JsonObject?, baseUrl: String): OpdsNavLink? {
        obj ?: return null
        val href = obj.stringField("href") ?: return null
        val navTitle = obj.stringField("title") ?: "Section"
        return OpdsNavLink(title = navTitle, href = resolveUrl(baseUrl, href))
    }

    private fun parseOpds2Publication(pub: JsonObject?, baseUrl: String): OpdsBookEntry? {
        pub ?: return null
        val pubMeta = pub["metadata"] as? JsonObject ?: return null
        val pubTitle = pubMeta.stringField("title") ?: return null
        val author = extractJsonAuthor(pubMeta)
        val links = (pub["links"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val epubLink = links.firstOrNull { link ->
            val type = link.stringField("type")?.lowercase().orEmpty()
            val href = link.stringField("href")?.lowercase().orEmpty()
            type.startsWith("application/epub+zip") || href.endsWith(".epub")
        } ?: return null

        val href = epubLink.stringField("href") ?: return null
        val resolvedHref = resolveUrl(baseUrl, href)
        val images = (pub["images"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val coverHref = images.firstOrNull()?.stringField("href")
            ?.let { resolveUrl(baseUrl, it) }
        val id = pubMeta.stringField("identifier") ?: resolvedHref
        val seriesObj = (pubMeta["belongsTo"] as? JsonObject)?.let { bt ->
            when (val s = bt["series"]) {
                is JsonObject -> s
                is JsonArray -> s.firstOrNull() as? JsonObject
                else -> null
            }
        }
        val seriesName = seriesObj?.stringField("name")
        val seriesIdx = (seriesObj?.get("position") as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()

        return OpdsBookEntry(
            id = id,
            title = pubTitle,
            author = author,
            summary = pubMeta.stringField("description"),
            language = pubMeta.stringField("language"),
            publisher = (pubMeta["publisher"] as? JsonObject)?.stringField("name")
                ?: pubMeta.stringField("publisher"),
            published = pubMeta.stringField("published")?.take(10),
            coverUrl = coverHref,
            epubDownloadUrl = resolvedHref,
            fileSizeLabel = null,
            series = seriesName,
            seriesIndex = seriesIdx,
        )
    }

    private fun extractJsonAuthor(metadata: JsonObject): String {
        val rawAuthor = metadata["author"] ?: return "Unknown author"
        return when (rawAuthor) {
            is JsonObject -> rawAuthor.stringField("name") ?: "Unknown author"
            is JsonArray -> rawAuthor.mapNotNull { el ->
                when (el) {
                    is JsonObject -> el.stringField("name")
                    else -> el.asFirstStringOrNull()
                }
            }.joinToString(", ").ifBlank { "Unknown author" }
            else -> rawAuthor.asFirstStringOrNull() ?: "Unknown author"
        }
    }

    private fun findJsonLinkHref(links: List<JsonObject>, relTarget: String): String? =
        links.firstOrNull { link ->
            when (val rel = link["rel"]) {
                is JsonArray -> rel.any { (it as? JsonPrimitive)?.contentOrNull == relTarget }
                is JsonPrimitive -> rel.contentOrNull == relTarget
                else -> false
            }
        }?.stringField("href")

    private fun JsonObject.stringField(key: String): String? =
        this[key]?.asFirstStringOrNull()

    private fun JsonElement.asFirstStringOrNull(): String? = when (this) {
        is JsonPrimitive -> contentOrNull?.takeIf { it.isNotBlank() }
        is JsonArray -> firstNotNullOfOrNull { it.asFirstStringOrNull() }
        is JsonObject -> (this["en"] ?: values.firstOrNull())?.asFirstStringOrNull()
    }

    private fun resolveUrl(baseUrl: String, href: String): String {
        val placeholder = "__NOCTU_SEARCH_TERMS__"
        val safeHref = href.replace("{searchTerms}", placeholder)
        val resolved = runCatching { URI.create(baseUrl).resolve(safeHref).toString() }.getOrDefault(safeHref)
        return resolved.replace(placeholder, "{searchTerms}")
    }

    private fun formatSize(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}
