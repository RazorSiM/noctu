package wtf.raz.noctu.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubParserTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parsesEpub2NcxCoverAndMalformedXhtml() {
        val epub = writeZip(
            "epub2.epub",
            mapOf(
                "META-INF/container.xml" to """
                    <?xml version="1.0"?>
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles>
                        <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                      </rootfiles>
                    </container>
                """.trimIndent(),
                "OEBPS/content.opf" to """
                    <?xml version="1.0"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>Moby-Dick</dc:title>
                        <dc:creator>Herman Melville</dc:creator>
                        <dc:language>en</dc:language>
                        <meta name="cover" content="cover-id"/>
                      </metadata>
                      <manifest>
                        <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                        <item id="cover-id" href="images/cover.jpg" media-type="image/jpeg"/>
                        <item id="ch1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine toc="ncx">
                        <itemref idref="ch1"/>
                      </spine>
                    </package>
                """.trimIndent(),
                "OEBPS/toc.ncx" to """
                    <?xml version="1.0"?>
                    <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/">
                      <navMap>
                        <navPoint id="np1" playOrder="1">
                          <navLabel><text>Chapter I. Loomings</text></navLabel>
                          <content src="text/ch1.xhtml#loomings"/>
                        </navPoint>
                      </navMap>
                    </ncx>
                """.trimIndent(),
                "OEBPS/text/ch1.xhtml" to """
                    <html><body>
                      <h1 id="loomings">Loomings</h1>
                      <p>Call me <b>Ishmael.<p>Some years ago—never mind how long precisely.
                    </body></html>
                """.trimIndent(),
                "OEBPS/images/cover.jpg" to "fake-jpg",
            ),
        )

        ZipFileEpubArchive(epub).use { archive ->
            val book = EpubParser.parseBook(archive)
            assertEquals("Moby-Dick", book.metadata.title)
            assertEquals("Herman Melville", book.metadata.authorDisplay)
            assertEquals("OEBPS/images/cover.jpg", book.metadata.coverHref)
            assertEquals(1, book.toc.size)
            assertEquals("Chapter I. Loomings", book.toc.first().title)
            assertEquals("OEBPS/text/ch1.xhtml", book.toc.first().href)
            assertEquals("loomings", book.toc.first().fragmentId)

            val chapter = EpubParser.parseChapter(archive, book.spine.first(), 0)
            assertTrue(chapter.blocks.any { it is BookBlock.Heading })
            assertTrue(chapter.blocks.count { it is BookBlock.Paragraph } >= 2)
        }
    }

    @Test
    fun parsesEpub3NavFootnotesAndImages() {
        val epub = writeZip(
            "epub3.epub",
            mapOf(
                "META-INF/container.xml" to """
                    <container version="1.0"><rootfiles><rootfile full-path="package.opf"/></rootfiles></container>
                """.trimIndent(),
                "package.opf" to """
                    <package version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>Invisible Cities</dc:title>
                        <dc:creator>Italo Calvino</dc:creator>
                      </metadata>
                      <manifest>
                        <item id="nav" href="nav.xhtml" properties="nav" media-type="application/xhtml+xml"/>
                        <item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/>
                        <item id="img1" href="map.png" properties="cover-image" media-type="image/png"/>
                      </manifest>
                      <spine><itemref idref="c1"/></spine>
                    </package>
                """.trimIndent(),
                "nav.xhtml" to """
                    <html><body>
                      <nav epub:type="toc">
                        <ol><li><a href="c1.xhtml">Cities &amp; Memory</a></li></ol>
                      </nav>
                    </body></html>
                """.trimIndent(),
                "c1.xhtml" to """
                    <html><body>
                      <h1>Cities &amp; Memory</h1>
                      <p>Kublai Khan listens<sup><a href="#fn1" epub:type="noteref">1</a></sup> carefully.</p>
                      <img src="map.png" alt="Venice sketch"/>
                      <aside id="fn1" epub:type="footnote">Translated by William Weaver.</aside>
                    </body></html>
                """.trimIndent(),
                "map.png" to "png-bytes",
            ),
        )

        ZipFileEpubArchive(epub).use { archive ->
            val book = EpubParser.parseBook(archive)
            assertEquals("Invisible Cities", book.metadata.title)
            assertEquals("map.png", book.metadata.coverHref)
            assertEquals("Cities & Memory", book.toc.first().title)

            val chapter = EpubParser.parseChapter(archive, book.spine.first(), 0)
            assertEquals("Translated by William Weaver.", chapter.footnotesById["fn1"])
            val para = chapter.blocks.filterIsInstance<BookBlock.Paragraph>().first()
            assertTrue(para.runs.any { it.linkTarget is LinkTarget.Footnote })
            assertTrue(chapter.blocks.any { it is BookBlock.ImageBlock && it.href == "map.png" })
        }
    }

    @Test(expected = DrmProtectedException::class)
    fun rejectsDrmEncryptedEpub() {
        val epub = writeZip(
            "drm.epub",
            mapOf(
                "META-INF/encryption.xml" to """
                    <encryption><EncryptedData><EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/></EncryptedData></encryption>
                """.trimIndent(),
                "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='content.opf'/></rootfiles></container>",
            ),
        )
        ZipFileEpubArchive(epub).use { EpubParser.parseBook(it) }
    }

    @Test(expected = FixedLayoutUnsupportedException::class)
    fun rejectsFixedLayoutEpub() {
        val epub = writeZip(
            "fxl.epub",
            mapOf(
                "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='content.opf'/></rootfiles></container>",
                "content.opf" to """
                    <package version="3.0">
                      <metadata><meta property="rendition:layout">pre-paginated</meta></metadata>
                      <manifest><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest>
                      <spine><itemref idref="c1"/></spine>
                    </package>
                """.trimIndent(),
            ),
        )
        ZipFileEpubArchive(epub).use { EpubParser.parseBook(it) }
    }

    @Test
    fun preservesPlusInPathsSvgImagesWrapperIdsAndLeadingStyledRunTrimming() {
        val resolved = EpubPathUtils.resolveRelative("OEBPS/text/ch1.xhtml", "../images/a+b%20c.png#fig1")
        assertEquals("OEBPS/images/a+b c.png", resolved)

        val epub = writeZip(
            "edge-cases.epub",
            mapOf(
                "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='content.opf'/></rootfiles></container>",
                "content.opf" to """
                    <package version="3.0">
                      <metadata><title>Edge Cases</title></metadata>
                      <manifest><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest>
                      <spine><itemref idref="c1"/></spine>
                    </package>
                """.trimIndent(),
                "c1.xhtml" to """
                    <html><body>
                      <section id="sec1">
                        <p><span>   </span><b>  Lead</b> and <i>trail  </i><span>   </span></p>
                      </section>
                      <figure>
                        <svg><image href="images/diagram+1.png"/></svg>
                      </figure>
                    </body></html>
                """.trimIndent(),
            ),
        )

        ZipFileEpubArchive(epub).use { archive ->
            val book = EpubParser.parseBook(archive)
            val chapter = EpubParser.parseChapter(archive, book.spine.first(), 0)
            val para = chapter.blocks.filterIsInstance<BookBlock.Paragraph>().first()
            assertEquals("sec1", para.htmlId)
            assertEquals("Lead", para.runs.first().text)
            assertEquals("trail", para.runs.last().text)
            val image = chapter.blocks.filterIsInstance<BookBlock.ImageBlock>().first()
            assertEquals("images/diagram+1.png", image.href)
        }
    }

    @Test
    fun parsesEpub2CalibreSeriesAndEpub3CollectionSeries() {
        val epub2 = writeZip(
            "series2.epub",
            mapOf(
                "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='content.opf'/></rootfiles></container>",
                "content.opf" to """
                    <package version="2.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>Foundation and Empire</dc:title>
                        <meta name="calibre:series" content="Foundation"/>
                        <meta name="calibre:series_index" content="2.0"/>
                      </metadata>
                      <manifest><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest>
                      <spine><itemref idref="c1"/></spine>
                    </package>
                """.trimIndent(),
                "c1.xhtml" to "<html><body><p>Text</p></body></html>",
            ),
        )
        ZipFileEpubArchive(epub2).use { archive ->
            val meta = EpubParser.parseBook(archive).metadata
            assertEquals("Foundation", meta.series)
            assertEquals(2.0f, meta.seriesIndex!!, 0.01f)
        }

        val epub3 = writeZip(
            "series3.epub",
            mapOf(
                "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='content.opf'/></rootfiles></container>",
                "content.opf" to """
                    <package version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>Words of Radiance</dc:title>
                        <meta property="belongs-to-collection" id="col1">The Stormlight Archive</meta>
                        <meta refines="#col1" property="group-position">2.5</meta>
                      </metadata>
                      <manifest><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest>
                      <spine><itemref idref="c1"/></spine>
                    </package>
                """.trimIndent(),
                "c1.xhtml" to "<html><body><p>Text</p></body></html>",
            ),
        )
        ZipFileEpubArchive(epub3).use { archive ->
            val meta = EpubParser.parseBook(archive).metadata
            assertEquals("The Stormlight Archive", meta.series)
            assertEquals(2.5f, meta.seriesIndex!!, 0.01f)
        }
    }

    private fun writeZip(name: String, entries: Map<String, String>): File {
        val file = tempFolder.newFile(name)
        ZipOutputStream(file.outputStream()).use { zos ->
            entries.forEach { (path, content) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return file
    }
}
