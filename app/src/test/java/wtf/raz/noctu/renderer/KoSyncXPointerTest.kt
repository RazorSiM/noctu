package wtf.raz.noctu.renderer

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import wtf.raz.noctu.epub.BookBlock
import wtf.raz.noctu.epub.EpubParser
import wtf.raz.noctu.epub.ParsedChapter
import wtf.raz.noctu.epub.StyledRun
import wtf.raz.noctu.epub.ZipFileEpubArchive
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class KoSyncXPointerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun emitsRealDomXPointerForWrappedSectionsAndHeadings() {
        val epub = writeEpub(
            "wrapped.epub",
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml">
            <body>
              <section>
                <div class="chapter">
                  <h1>Chapter One</h1>
                  <blockquote><p>An epigraph</p></blockquote>
                  <p>First paragraph.</p>
                  <p>Second paragraph with enough words.</p>
                </div>
              </section>
            </body>
            </html>
            """.trimIndent(),
        )

        ZipFileEpubArchive(epub).use { archive ->
            val book = EpubParser.parseBook(archive)
            val chapter = EpubParser.parseChapter(archive, book.spine.first(), 0)
            val paragraphs = chapter.blocks.filterIsInstance<BookBlock.Paragraph>()
            assertEquals(2, paragraphs.size)

            val firstParaLoc = BookLocation(0, paragraphs[0].startCharOffset)
            assertEquals(
                "/body/DocFragment[1]/body/section/div/p[1]/text().0",
                KoSyncLocationMapper.toBestEffortXPointer(firstParaLoc, chapter),
            )

            val secondParaLoc = BookLocation(0, paragraphs[1].startCharOffset + 7)
            assertEquals(
                "/body/DocFragment[1]/body/section/div/p[2]/text().7",
                KoSyncLocationMapper.toBestEffortXPointer(secondParaLoc, chapter),
            )
        }
    }

    @Test
    fun emitsInlineNodeAndIndexedSiblingPaths() {
        val epub = writeEpub(
            "inline.epub",
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml">
            <body>
              <div class="a"><p>Alpha</p></div>
              <div class="b">
                <p>Start <em>italic</em> end</p>
                <ul>
                  <li>First item</li>
                  <li>Second item</li>
                </ul>
              </div>
            </body>
            </html>
            """.trimIndent(),
        )

        ZipFileEpubArchive(epub).use { archive ->
            val book = EpubParser.parseBook(archive)
            val chapter = EpubParser.parseChapter(archive, book.spine.first(), 0)
            val secondPara = chapter.blocks.filterIsInstance<BookBlock.Paragraph>()[1]

            // "Start " (len 6), "italic" (len 6), " end" (len 4)
            assertEquals(
                "/body/DocFragment[1]/body/div[2]/p/text()[1].2",
                KoSyncLocationMapper.toBestEffortXPointer(
                    BookLocation(0, secondPara.startCharOffset + 2),
                    chapter,
                ),
            )
            assertEquals(
                "/body/DocFragment[1]/body/div[2]/p/em/text().3",
                KoSyncLocationMapper.toBestEffortXPointer(
                    BookLocation(0, secondPara.startCharOffset + 9),
                    chapter,
                ),
            )
            assertEquals(
                "/body/DocFragment[1]/body/div[2]/p/text()[2].1",
                KoSyncLocationMapper.toBestEffortXPointer(
                    BookLocation(0, secondPara.startCharOffset + 13),
                    chapter,
                ),
            )

            val listBlock = chapter.blocks.filterIsInstance<BookBlock.ListBlock>().single()
            assertEquals(
                "/body/DocFragment[1]/body/div[2]/ul/li[2]/text().1",
                KoSyncLocationMapper.toBestEffortXPointer(
                    BookLocation(0, listBlock.startCharOffset + "First item".length + 2),
                    chapter,
                ),
            )
        }
    }

    @Test
    fun fallsBackGracefullyWithoutDomMetadataAndParsesIndexedTextNodes() {
        val chapter = ParsedChapter(
            spineIndex = 1,
            href = "ch2.xhtml",
            title = "Chapter 2",
            blocks = listOf(
                BookBlock.Paragraph(runs = listOf(StyledRun("Hello world")), startCharOffset = 0),
            ),
            footnotesById = emptyMap(),
            totalChars = 12,
        )

        assertEquals(
            "/body/DocFragment[2]/body/p[1]/text().4",
            KoSyncLocationMapper.toBestEffortXPointer(BookLocation(1, 4), chapter),
        )

        val loc = KoSyncLocationMapper.fromRemoteProgress(
            xpointer = "/body/DocFragment[2]/body/div/p[3]/text()[1].42",
            percentage = 0.5f,
            chapterCharCounts = listOf(1000, 1000),
        )
        assertEquals(1, loc.chapterIndex)
    }

    private fun writeEpub(name: String, chapterXhtml: String): File {
        val file = tempFolder.newFile(name)
        ZipOutputStream(file.outputStream()).use { zos ->
            fun add(entryName: String, content: String) {
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            add("mimetype", "application/epub+zip")
            add(
                "META-INF/container.xml",
                """<container version="1.0"><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""",
            )
            add(
                "OEBPS/content.opf",
                """
                <package version="3.0" xmlns="http://www.idpf.org/2007/opf">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Test</dc:title></metadata>
                  <manifest><item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/></manifest>
                  <spine><itemref idref="ch1"/></spine>
                </package>
                """.trimIndent(),
            )
            add("OEBPS/ch1.xhtml", chapterXhtml)
        }
        return file
    }
}
