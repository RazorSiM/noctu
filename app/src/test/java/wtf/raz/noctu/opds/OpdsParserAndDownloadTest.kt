package wtf.raz.noctu.opds

import androidx.room.Room
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import wtf.raz.noctu.core.db.BookStatus
import wtf.raz.noctu.core.db.BookmarkEntity
import wtf.raz.noctu.core.db.NoctuDatabase
import wtf.raz.noctu.library.BookStorage
import wtf.raz.noctu.library.LibraryFilter
import wtf.raz.noctu.library.LibraryRepository
import wtf.raz.noctu.library.matchesCatalogEntry
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpdsParserAndDownloadTest {
    private lateinit var server: MockWebServer
    private lateinit var db: NoctuDatabase
    private lateinit var repo: LibraryRepository
    private lateinit var downloadManager: OpdsDownloadManager

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val app = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(app, NoctuDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = BookStorage(app)
        repo = LibraryRepository(app, db, storage)
        downloadManager = OpdsDownloadManager(OkHttpClient(), storage, repo)
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
    }

    @Test
    fun parsesOpds12AtomFeedWithNavAndAcquisition() {
        val atomXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom" xmlns:dc="http://purl.org/dc/terms/">
              <title>Home Calibre</title>
              <link rel="search" href="/opds/search?q={searchTerms}" type="application/atom+xml"/>
              <link rel="next" href="/opds/recent?page=2" type="application/atom+xml"/>
              <entry>
                <title>Authors</title>
                <link rel="subsection" href="/opds/authors" type="application/atom+xml;profile=opds-catalog"/>
              </entry>
              <entry>
                <id>urn:uuid:123</id>
                <title>Solaris</title>
                <author><name>Stanisław Lem</name></author>
                <dc:language>en</dc:language>
                <summary>Ocean planet mystery.</summary>
                <link rel="http://opds-spec.org/acquisition" href="/books/solaris.epub" type="application/epub+zip" length="1250000"/>
              </entry>
            </feed>
        """.trimIndent()

        val feed = OpdsParser.parse(atomXml, "http://opds.home.arpa/opds")
        assertEquals("Home Calibre", feed.title)
        assertEquals("OPDS 1.2", feed.protocolVersion)
        assertEquals("http://opds.home.arpa/opds/recent?page=2", feed.nextPageUrl)
        assertEquals("http://opds.home.arpa/opds/search?q={searchTerms}", feed.searchUrl)
        assertEquals(1, feed.navigationLinks.size)
        assertEquals("http://opds.home.arpa/opds/authors", feed.navigationLinks.first().href)
        assertEquals(1, feed.entries.size)
        val book = feed.entries.first()
        assertEquals("Solaris", book.title)
        assertEquals("Stanisław Lem", book.author)
        assertEquals("http://opds.home.arpa/books/solaris.epub", book.epubDownloadUrl)
        assertEquals("1.2 MB", book.fileSizeLabel)
    }

    @Test
    fun searchesOpenSearchDescriptorWithOptionalStartPage() = runBlocking {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/opensearchdescription+xml")
                .setBody(
                    """
                    <OpenSearchDescription xmlns="http://a9.com/-/spec/opensearch/1.1/">
                      <Url type="application/atom+xml" template="search?q={searchTerms}&amp;page={startPage?}"/>
                    </OpenSearchDescription>
                    """.trimIndent(),
                ),
        )
        server.enqueue(
            MockResponse().setBody(
                """<feed xmlns="http://www.w3.org/2005/Atom"><title>Search results</title></feed>""",
            ),
        )

        val result = OpdsClient(OkHttpClient()).search(server.url("/opds/search").toString(), "A book")

        assertEquals("Search results", result.title)
        assertEquals("/opds/search", server.takeRequest().path)
        assertEquals("/opds/search?q=A+book&page=1", server.takeRequest().path)
    }

    @Test
    fun parsesOpds20JsonFeed() {
        val json = """
            {
              "metadata": { "title": "OPDS 2.0 Feed" },
              "links": [
                { "rel": "next", "href": "/opds2?page=2" }
              ],
              "navigation": [
                { "title": "Fiction", "href": "/opds2/fiction" }
              ],
              "publications": [
                {
                  "metadata": {
                    "identifier": "urn:isbn:1",
                    "title": "Ficciones",
                    "author": { "name": "Jorge Luis Borges" },
                    "language": "es"
                  },
                  "links": [
                    { "rel": "http://opds-spec.org/acquisition", "href": "/files/ficciones.epub", "type": "application/epub+zip" }
                  ]
                }
              ]
            }
        """.trimIndent()

        val feed = OpdsParser.parse(json, "https://books.example/opds2", "application/opds+json")
        assertEquals("OPDS 2.0", feed.protocolVersion)
        assertEquals("https://books.example/opds2?page=2", feed.nextPageUrl)
        assertEquals(1, feed.navigationLinks.size)
        assertEquals("Ficciones", feed.entries.first().title)
        assertEquals("Jorge Luis Borges", feed.entries.first().author)
    }

    @Test
    fun downloadsAndDeduplicatesConcurrentRequestsForSameBook() = runBlocking {
        val epubBytes = buildMinimalEpubBytes("Piranesi", "Susanna Clarke")
        server.enqueue(MockResponse().setBody(okio.Buffer().write(epubBytes)))

        val entry = OpdsBookEntry(
            id = "piranesi",
            title = "Piranesi",
            author = "Susanna Clarke",
            epubDownloadUrl = server.url("/piranesi.epub").toString(),
        )

        val results = listOf(
            async { downloadManager.downloadBook(entry) },
            async { downloadManager.downloadBook(entry) },
        ).awaitAll()

        assertTrue(results.all { it.isSuccess })
        assertEquals(1, server.requestCount)
        val stored = repo.observeBooks(LibraryFilter.ALL, "").first()
        assertEquals(1, stored.size)
        assertEquals("Piranesi", stored.first().title)
    }

    @Test
    fun parsesOpds20GroupsFeed() {
        val json = """
            {
              "metadata": { "title": "Grouped OPDS 2.0" },
              "groups": [
                {
                  "metadata": { "title": "Browse" },
                  "links": [ { "rel": "self", "href": "/opds2/browse" } ],
                  "navigation": [
                    { "title": "Recently Added", "href": "/opds2/recent" }
                  ],
                  "publications": [
                    {
                      "metadata": { "title": "Blindsight", "author": "Peter Watts" },
                      "links": [
                        { "rel": "http://opds-spec.org/acquisition", "href": "books/blindsight.epub", "type": "application/epub+zip; charset=utf-8" }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val feed = OpdsParser.parse(json, "https://books.example/opds2/", "application/opds+json")
        assertEquals(2, feed.navigationLinks.size)
        assertEquals("https://books.example/opds2/browse", feed.navigationLinks[0].href)
        assertEquals("https://books.example/opds2/recent", feed.navigationLinks[1].href)
        assertEquals(1, feed.entries.size)
        assertEquals("Blindsight", feed.entries.first().title)
        assertEquals("https://books.example/opds2/books/blindsight.epub", feed.entries.first().epubDownloadUrl)
    }

    @Test
    fun excludesNonEpubAcquisitionAndImageOnlyEntriesFromNavigationLinks() {
        val atomXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Mixed Feed</title>
              <entry>
                <title>PDF Only Book</title>
                <link rel="http://opds-spec.org/acquisition" href="/books/doc.pdf" type="application/pdf"/>
                <link rel="http://opds-spec.org/image/thumbnail" href="/covers/doc.jpg" type="image/jpeg"/>
              </entry>
              <entry>
                <title>Parameterized EPUB Book</title>
                <author><name>Ursula K. Le Guin</name></author>
                <link rel="http://opds-spec.org/acquisition" href="/books/earthsea.epub" type="application/epub+zip; charset=utf-8"/>
              </entry>
            </feed>
        """.trimIndent()

        val feed = OpdsParser.parse(atomXml, "http://opds.home.arpa/opds")
        assertEquals(0, feed.navigationLinks.size)
        assertEquals(1, feed.entries.size)
        assertEquals("Parameterized EPUB Book", feed.entries.first().title)
    }

    @Test(expected = java.io.IOException::class)
    fun throwsClearErrorWhenServerReturnsHtml() {
        OpdsParser.parse(
            body = "<html><body><h1>Login</h1></body></html>",
            baseUrl = "http://opds.home.arpa/",
            contentType = "text/html; charset=utf-8",
        )
    }

    @Test
    fun resolvesRelativeLinksAgainstRedirectedFinalUrl() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "/catalog/v1/feed.xml"),
        )
        server.enqueue(
            MockResponse()
                .addHeader("Content-Type", "application/atom+xml")
                .setBody(
                    """
                    <?xml version="1.0" encoding="utf-8"?>
                    <feed xmlns="http://www.w3.org/2005/Atom">
                      <title>Redirected</title>
                      <entry>
                        <title>Sub</title>
                        <link rel="subsection" href="sub/list.xml" type="application/atom+xml"/>
                      </entry>
                    </feed>
                    """.trimIndent(),
                ),
        )

        val client = OpdsClient(OkHttpClient())
        val feed = client.fetchFeed(server.url("/opds").toString())
        assertEquals(1, feed.navigationLinks.size)
        assertEquals(server.url("/catalog/v1/sub/list.xml").toString(), feed.navigationLinks.first().href)
    }

    @Test
    fun clearCompletedForBookAllowsFreshRedownloadAfterDelete() = runBlocking {
        val url = server.url("/piranesi-readd.epub").toString()
        val epubBytes = buildMinimalEpubBytes("Piranesi", "Susanna Clarke")
        server.enqueue(MockResponse().setBody(okio.Buffer().write(epubBytes)))
        server.enqueue(MockResponse().setBody(okio.Buffer().write(epubBytes)))

        val entry = OpdsBookEntry(
            id = "piranesi-readd",
            title = "Piranesi",
            author = "Susanna Clarke",
            epubDownloadUrl = url,
        )

        val first = downloadManager.downloadBook(entry).getOrThrow()
        assertEquals(DownloadState.Completed(first.id), downloadManager.downloads.value[url])

        repo.deleteBook(first)
        downloadManager.clearCompletedForBook(first.id)
        assertTrue(url !in downloadManager.downloads.value)

        val second = downloadManager.downloadBook(entry).getOrThrow()
        assertEquals("Piranesi", second.title)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun catalogCredentialsFollowTheConfiguredOriginAcrossBrowseSearchAndDownloads() = runBlocking {
        MockWebServer().use { public ->
            public.start()
            val base = server.url("/catalog")
            val auth = CatalogAuth(base.toString(), "fixture-user", "fixture-pass")
            val basic = Credentials.basic("fixture-user", "fixture-pass")
            val client = OpdsClient(OkHttpClient())
            assertFalse(auth.allows(base.newBuilder().scheme("https").build()))
            assertFalse(auth.allows(public.url("/")))

            server.enqueue(atomResponse("Private Catalog"))
            assertEquals("Private Catalog", client.fetchFeed(base.toString(), auth).title)
            assertEquals(basic, server.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Authorization"))

            public.enqueue(atomResponse("Public navigation"))
            assertEquals("Public navigation", client.fetchFeed(public.url("/nav").toString(), auth).title)
            assertNull(public.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Authorization"))

            server.enqueue(redirect(public.url("/descriptor").toString()))
            public.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/opensearchdescription+xml")
                    .setBody(
                        """<OpenSearchDescription><Url type="application/atom+xml" template="search?q={searchTerms}"/></OpenSearchDescription>""",
                    ),
            )
            public.enqueue(redirect(server.url("/results").toString()))
            server.enqueue(atomResponse("Search results"))
            assertEquals("Search results", client.search(server.url("/search").toString(), "example", auth).title)
            assertEquals(basic, server.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Authorization"))
            assertNull(public.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Authorization"))
            assertNull(public.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Authorization"))
            assertEquals(basic, server.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Authorization"))

            val direct = OpdsBookEntry("direct", "Direct", "Author", epubDownloadUrl = server.url("/direct.epub").toString())
            val redirected = OpdsBookEntry("redirected", "Redirected", "Author", epubDownloadUrl = server.url("/indirect.epub").toString())
            val external = OpdsBookEntry("external", "External", "Author", epubDownloadUrl = public.url("/external.epub").toString())
            server.enqueue(epubResponse(direct.title))
            server.enqueue(redirect(public.url("/public.epub").toString()))
            public.enqueue(epubResponse(redirected.title))
            public.enqueue(epubResponse(external.title))
            listOf(direct, redirected, external).forEach { downloadManager.downloadBook(it, auth).getOrThrow() }
            assertEquals(3, repo.observeBooks(LibraryFilter.ALL, "").first().size)
            assertEquals(basic, server.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Authorization"))
            assertEquals(basic, server.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Authorization"))
            assertNull(public.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Authorization"))
            assertNull(public.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Authorization"))
        }
    }

    @Test
    fun crossOriginAuthFailureAndMalformedUrlHaveSafeDiagnostics() = runBlocking {
        MockWebServer().use { other ->
            other.start()
            other.enqueue(
                MockResponse().setResponseCode(401)
                    .setHeader("WWW-Authenticate", "Basic realm=private-fixture-header")
                    .setBody("private-fixture-body"),
            )
            val auth = CatalogAuth(server.url("/").toString(), "private-fixture-user", "private-fixture-pass")
            val acquisition = OpdsBookEntry(
                "private", "Private", "Author", epubDownloadUrl = other.url("/epub?q=private-fixture-query").toString(),
            )
            val result = downloadManager.downloadBook(acquisition, auth)
            val diagnostic = result.exceptionOrNull()!!.stackTraceToString()
            assertTrue(diagnostic.contains("Catalog download failed (HTTP 401)"))
            assertTrue(diagnostic.contains("different origin"))
            assertFalse(diagnostic.contains("private-fixture-"))
            assertFalse(diagnostic.contains(other.url("/").toString()))
            assertNull(other.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Authorization"))
            assertTrue(downloadManager.downloads.value[acquisition.epubDownloadUrl] is DownloadState.Failed)

            val malformed = runCatching {
                OpdsClient(OkHttpClient()).fetchFeed("private-fixture-malformed-url", auth)
            }.exceptionOrNull()
            assertTrue(malformed!!.message.orEmpty().contains("Catalog browse"))
            assertFalse(malformed.stackTraceToString().contains("private-fixture-"))
        }
    }

    @Test
    fun parsesOpds20WithArrayLanguageAndLocalizedTitleAndSurfacesDrmError() = runBlocking {
        val json = """
            {
              "metadata": { "title": { "en": "Localized OPDS" } },
              "publications": [
                {
                  "metadata": {
                    "title": { "en": "Solaris" },
                    "author": [ { "name": "Stanisław Lem" } ],
                    "language": ["en", "pl"]
                  },
                  "links": [
                    { "rel": "http://opds-spec.org/acquisition", "href": "/solaris.epub", "type": "application/epub+zip" }
                  ]
                }
              ]
            }
        """.trimIndent()
        val feed = OpdsParser.parse(json, "https://books.example/opds2", "application/opds+json")
        assertEquals("Localized OPDS", feed.title)
        assertEquals("Solaris", feed.entries.single().title)
        assertEquals("en", feed.entries.single().language)

        val drmBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("META-INF/encryption.xml"))
                zos.write("""<encryption><EncryptedData><EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/></EncryptedData></encryption>""".toByteArray())
                zos.closeEntry()
            }
        }.toByteArray()
        server.enqueue(MockResponse().setBody(okio.Buffer().write(drmBytes)))
        val entry = OpdsBookEntry("drm", "DRM Book", "Author", epubDownloadUrl = server.url("/drm.epub").toString())
        val result = downloadManager.downloadBook(entry)
        assertTrue(result.isFailure)
        val state = downloadManager.downloads.value[entry.epubDownloadUrl] as DownloadState.Failed
        assertTrue(state.message.contains("DRM-encrypted"))
    }

    @Test
    fun parsesSeriesMetadataMatchesByCatalogIdAndRefreshesInPlacePreservingProgress() = runBlocking {
        val atomWithSeries = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom" xmlns:calibre="http://calibre-ebook.com/opds">
              <title>Series Feed</title>
              <entry>
                <id>urn:catalog:book:42</id>
                <title>Dune</title>
                <author><name>Frank Herbert</name></author>
                <calibre:series>Dune Chronicles</calibre:series>
                <calibre:series_index>1</calibre:series_index>
                <link rel="http://opds-spec.org/acquisition" href="/dune.epub" type="application/epub+zip"/>
              </entry>
            </feed>
        """.trimIndent()
        val parsedAtom = OpdsParser.parse(atomWithSeries, "http://opds.example/opds")
        val entry = parsedAtom.entries.single()
        assertEquals("Dune Chronicles", entry.series)
        assertEquals(1.0f, entry.seriesIndex!!, 0.01f)

        val opds2WithSeries = """
            {
              "metadata": { "title": "OPDS2 Series" },
              "publications": [
                {
                  "metadata": {
                    "identifier": "urn:uuid:99",
                    "title": "Dune Messiah",
                    "author": "Frank Herbert",
                    "belongsTo": { "series": { "name": "Dune Chronicles", "position": 2 } }
                  },
                  "links": [
                    { "rel": "http://opds-spec.org/acquisition", "href": "/messiah.epub", "type": "application/epub+zip" }
                  ]
                }
              ]
            }
        """.trimIndent()
        val parsedJson = OpdsParser.parse(opds2WithSeries, "http://opds.example/opds2", "application/opds+json")
        assertEquals("Dune Chronicles", parsedJson.entries.single().series)
        assertEquals(2.0f, parsedJson.entries.single().seriesIndex!!, 0.01f)

        val downloadEntry = entry.copy(epubDownloadUrl = server.url("/dune-v1.epub").toString())
        server.enqueue(epubResponse("Dune"))
        val downloaded = downloadManager.downloadBook(downloadEntry, catalogId = "cat-1").getOrThrow()
        assertEquals("cat-1", downloaded.catalogId)
        assertEquals("urn:catalog:book:42", downloaded.catalogEntryId)

        // Advance progress and add a bookmark, then rename title in catalog entry and refresh in place.
        db.bookDao().updateProgress(downloaded.id, 1, 42, 0.45f, BookStatus.READING, 999L)
        db.bookmarkDao().insert(BookmarkEntity("bm1", downloaded.id, 1, 42, "Chapter 1", 999L))

        val renamedEntry = downloadEntry.copy(title = "Dune (Anniversary Edition)")
        val updatedBook = db.bookDao().getById(downloaded.id)!!
        assertTrue(updatedBook.matchesCatalogEntry(renamedEntry, "cat-1"))

        server.enqueue(epubResponse("Dune (Anniversary Edition)"))
        val refreshed = downloadManager.refreshBook(
            existingBook = updatedBook,
            downloadUrl = renamedEntry.epubDownloadUrl,
            entry = renamedEntry,
            catalogId = "cat-1",
        ).getOrThrow()

        assertEquals(downloaded.id, refreshed.id)
        assertEquals("Dune (Anniversary Edition)", refreshed.title)
        assertEquals(1, refreshed.currentChapterIndex)
        assertEquals(42, refreshed.currentCharOffset)
        assertEquals(0.45f, refreshed.progressPercent, 0.001f)
        assertEquals(BookStatus.READING, refreshed.status)
        assertEquals(1, db.bookmarkDao().observeForBook(downloaded.id).first().size)
    }

    private fun redirect(to: String) = MockResponse().setResponseCode(302).setHeader("Location", to)

    private fun atomResponse(title: String) = MockResponse()
        .setHeader("Content-Type", "application/atom+xml")
        .setBody("""<feed xmlns="http://www.w3.org/2005/Atom"><title>$title</title></feed>""")

    private fun epubResponse(title: String) =
        MockResponse().setBody(okio.Buffer().write(buildMinimalEpubBytes(title, "Author")))

    private fun buildMinimalEpubBytes(title: String, author: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            val files = mapOf(
                "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='content.opf'/></rootfiles></container>",
                "content.opf" to """
                    <package version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>$title</dc:title>
                        <dc:creator>$author</dc:creator>
                      </metadata>
                      <manifest><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest>
                      <spine><itemref idref="c1"/></spine>
                    </package>
                """.trimIndent(),
                "c1.xhtml" to "<html><body><p>The Beauty of the House is immeasurable.</p></body></html>",
            )
            files.forEach { (name, text) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
