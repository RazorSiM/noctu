package wtf.raz.noctu.ui.reader

import android.graphics.RectF
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import wtf.raz.noctu.AppContainer
import wtf.raz.noctu.core.db.BookEntity
import wtf.raz.noctu.core.db.BookSourceType
import wtf.raz.noctu.renderer.ViewportSpec
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderControllerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun reflowPreservesSavedAndSyncProgressWhenThePageStartMoves() = runBlocking {
        val container = AppContainer(RuntimeEnvironment.getApplication())
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val dao = container.database.bookDao()
        val book = BookEntity(
            id = "reflow",
            sourceType = BookSourceType.MANAGED,
            fileUri = createEpub(),
            title = "Reflow",
            author = "",
            partialMd5 = "fixture",
            filenameHash = "fixture",
            totalCharLength = 30_000,
        )
        dao.upsert(book)
        val reader = ReaderController(book.id, container, scope)
        try {
            reader.updateViewport(ViewportSpec(600, 760, 2f, 2f))
            withTimeout(10_000) {
                reader.state.first { it.currentPage != null }
                reader.nextPage()
                val original = reader.state.first { it.currentPageInChapter == 1 }.currentPage!!
                val saved = dao.observeById(book.id).first { it?.currentCharOffset == original.startCharOffset }!!
                val syncProgress = checkNotNull(reader.takeAutoPushIfNeeded())

                container.layoutPreferences.update { it.copy(fontSizeSp = 30f, lineSpacing = 2f) }
                val reflowed = reader.state.first { it.currentPage !== original }.currentPage!!
                assertNotEquals(original.startCharOffset, reflowed.startCharOffset)
                val afterReflow = dao.observeById(book.id).first { it?.lastReadAt != saved.lastReadAt }!!
                assertEquals(original.startCharOffset, afterReflow.currentCharOffset)
                assertEquals(syncProgress, reader.currentKoSyncProgress())
                assertEquals(null, reader.takeAutoPushIfNeeded())
            }
        } finally {
            reader.close()
            scope.cancel()
        }
    }

    @Test
    fun pageTurnWhileAnUploadIsInFlightRemainsEligibleForAutomaticUpload() = runBlocking {
        val container = AppContainer(RuntimeEnvironment.getApplication())
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val book = BookEntity(
            id = "upload",
            sourceType = BookSourceType.MANAGED,
            fileUri = createEpub(),
            title = "Upload fixture",
            author = "",
            partialMd5 = "fixture",
            filenameHash = "fixture",
            totalCharLength = 30_000,
        )
        container.database.bookDao().upsert(book)
        val reader = ReaderController(book.id, container, scope)
        try {
            reader.updateViewport(ViewportSpec(600, 760, 2f, 2f))
            withTimeout(10_000) {
                reader.state.first { it.currentPage != null }
                reader.nextPage()
                reader.state.first { it.currentPageInChapter == 1 }
                val sent = checkNotNull(reader.currentKoSyncProgress())
                val serverResponse = CompletableDeferred<Unit>()
                val upload = async {
                    serverResponse.await()
                    reader.markProgressSubmitted(sent)
                }
                reader.nextPage()
                reader.state.first { it.currentPageInChapter == 2 }
                serverResponse.complete(Unit)
                upload.await()

                val nextUpload = checkNotNull(reader.takeAutoPushIfNeeded())
                assertNotEquals(sent.location, nextUpload.location)
                assertNotEquals(sent.xpointer, nextUpload.xpointer)
                assertEquals(reader.currentKoSyncProgress(), nextUpload)
            }
        } finally {
            reader.close()
            scope.cancel()
        }
    }

    @Test
    fun footnoteBlockFallbackAndCachedChapterImagesWorkAfterReopen() = runBlocking {
        val container = AppContainer(RuntimeEnvironment.getApplication())
        val png1x1 = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(), 0x89.toByte(),
            0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41, 0x54,
            0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00, 0x05, 0x00, 0x01,
            0x0D, 0x0A, 0x2D, 0xB4.toByte(),
            0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
            0xAE.toByte(), 0x42, 0x60, 0x82.toByte(),
        )
        val file = tempFolder.newFile("illustrated.epub")
        ZipOutputStream(file.outputStream()).use { zip ->
            val textEntries = mapOf(
                "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="book.opf"/></rootfiles></container>""",
                "book.opf" to """
                    <package version="3.0">
                        <metadata><title>Illustrated</title></metadata>
                        <manifest>
                            <item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/>
                            <item id="c2" href="c2.xhtml" media-type="application/xhtml+xml"/>
                        </manifest>
                        <spine><itemref idref="c1"/><itemref idref="c2"/></spine>
                    </package>
                """.trimIndent(),
                "c1.xhtml" to """<html><body><img src="fig.png" alt="Figure"/><p id="note_ref">Endnote body text.</p></body></html>""",
                "c2.xhtml" to """<html><body><p>Second chapter body.</p></body></html>""",
            )
            for ((path, text) in textEntries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry("fig.png"))
            zip.write(png1x1)
            zip.closeEntry()
        }

        val book = BookEntity(
            id = "illustrated",
            sourceType = BookSourceType.MANAGED,
            fileUri = file.absolutePath,
            title = "Illustrated",
            author = "",
            partialMd5 = "img-md5",
            filenameHash = "img-name",
            totalCharLength = 200,
        )
        container.database.bookDao().upsert(book)

        val scope1 = CoroutineScope(coroutineContext + SupervisorJob())
        val reader1 = ReaderController(book.id, container, scope1)
        try {
            reader1.updateViewport(ViewportSpec(600, 760, 2f, 2f))
            withTimeout(10_000) {
                val state1 = reader1.state.first { it.currentPage != null }
                assertTrue("fig.png" in state1.imageBitmaps)

                reader1.openFootnote("c1.xhtml", "note_ref")
                val popup = reader1.state.first { it.footnotePopup != null }.footnotePopup!!
                assertEquals("Endnote body text.", popup.body)

                // Rapid navigation: jump to chapter 1 then immediately to chapter 0; final state must be chapter 0
                reader1.jumpToLocation(wtf.raz.noctu.renderer.BookLocation(1, 0), pushReturnPoint = false)
                reader1.jumpToLocation(wtf.raz.noctu.renderer.BookLocation(0, 0), pushReturnPoint = false)
                val settled = reader1.state.first { it.currentChapterIndex == 0 && it.currentPage != null }
                assertEquals(0, settled.currentChapterIndex)
            }
        } finally {
            reader1.close()
            scope1.cancel()
        }

        // Reopen with the same container (warm ChapterPageCache) and verify imageBitmaps still load
        val scope2 = CoroutineScope(coroutineContext + SupervisorJob())
        val reader2 = ReaderController(book.id, container, scope2)
        try {
            reader2.updateViewport(ViewportSpec(600, 760, 2f, 2f))
            withTimeout(10_000) {
                val reopened = reader2.state.first { it.currentPage != null }
                assertTrue("fig.png" in reopened.imageBitmaps)

                reader2.openWordLookup("Ishmael", RectF(10f, 10f, 80f, 30f))
                val withLookup = reader2.state.first { it.wordLookup != null }
                assertEquals("Ishmael", withLookup.wordLookup?.word)
                reader2.dismissWordLookup()
                val afterDismiss = reader2.state.first { it.wordLookup == null }
                assertEquals(null, afterDismiss.wordLookup)
            }
        } finally {
            reader2.close()
            scope2.cancel()
        }
    }

    private fun createEpub(): String {
        val file = tempFolder.newFile("reflow.epub")
        val chapter = "<html><body>" + "<p>${"A line of sample reading text. ".repeat(10)}</p>".repeat(100) + "</body></html>"
        val entries = mapOf(
            "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="book.opf"/></rootfiles></container>""",
            "book.opf" to """
                <package version="3.0">
                    <metadata><title>Reflow</title></metadata>
                    <manifest><item id="chapter" href="chapter.xhtml" media-type="application/xhtml+xml"/></manifest>
                    <spine><itemref idref="chapter"/></spine>
                </package>
            """.trimIndent(),
            "chapter.xhtml" to chapter,
        )
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((path, text) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return file.absolutePath
    }
}
