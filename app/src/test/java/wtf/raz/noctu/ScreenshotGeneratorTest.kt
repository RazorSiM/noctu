package wtf.raz.noctu

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import wtf.raz.noctu.core.db.BookEntity
import wtf.raz.noctu.core.db.BookStatus
import wtf.raz.noctu.core.db.CatalogEntity
import wtf.raz.noctu.epub.EpubParser
import wtf.raz.noctu.epub.plainText
import wtf.raz.noctu.ui.catalogs.CatalogsScreen
import wtf.raz.noctu.ui.library.LibraryScreen
import wtf.raz.noctu.ui.reader.ReaderScreen
import wtf.raz.noctu.ui.settings.SettingsScreen
import wtf.raz.noctu.ui.theme.NoctuTheme
import wtf.raz.noctu.ui.theme.ReadingTheme
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class ScreenshotGeneratorTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var server: MockWebServer

    private enum class ScreenShotTarget { LIBRARY, READER, CATALOGS, SETTINGS }

    private var activeTarget by mutableStateOf(ScreenShotTarget.LIBRARY)
    private var readerBookId by mutableStateOf("")

    @Before
    fun setUp() {
        Assume.assumeTrue(
            "Screenshot generation is opt-in via -Dnoctu.generateScreenshots=true",
            System.getProperty("noctu.generateScreenshots") == "true",
        )
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        if (::server.isInitialized) {
            server.shutdown()
        }
    }

    @Test
    fun captureAllScreenshots() {
        val seedDir = File(
            System.getProperty("noctu.seedDir")
                ?: error("Set -Dnoctu.seedDir=<path>"),
        )
        val outDir = File(
            System.getProperty("noctu.screenshotOutDir")
                ?: "docs/screenshots",
        ).apply { mkdirs() }

        val app = composeRule.activity.application as NoctuApplication
        val container = app.container

        val importedBooks = runBlocking {
            seedBooksAndPrefs(container, seedDir)
        }
        val mobyDick = importedBooks.firstOrNull { it.title.contains("Moby", ignoreCase = true) }
            ?: importedBooks.first()
        readerBookId = mobyDick.id

        composeRule.runOnUiThread {
            val window = composeRule.activity.window
            composeRule.activity.actionBar?.hide()
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.decorView.setBackgroundColor(Color.BLACK)
        }

        composeRule.setContent {
            NoctuTheme(theme = ReadingTheme.OLED_WARM) {
                when (activeTarget) {
                    ScreenShotTarget.LIBRARY -> LibraryScreen(
                        container = container,
                        onOpenBook = {},
                        onOpenCatalogs = {},
                        onOpenSettings = {},
                    )
                    ScreenShotTarget.READER -> ReaderScreen(
                        bookId = readerBookId,
                        container = container,
                        onBack = {},
                    )
                    ScreenShotTarget.CATALOGS -> CatalogsScreen(
                        container = container,
                        onOpenBook = {},
                        onOpenLibrary = {},
                    )
                    ScreenShotTarget.SETTINGS -> SettingsScreen(
                        container = container,
                        onBack = {},
                    )
                }
            }
        }

        // 1. Library
        activeTarget = ScreenShotTarget.LIBRARY
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Moby", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        settle(frames = 10, sleepMs = 400)
        saveDecorViewPng(File(outDir, "library.png"))

        // 2. Clean OLED Reader (Moby-Dick prose)
        activeTarget = ScreenShotTarget.READER
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Opening", substring = true).fetchSemanticsNodes().isEmpty()
        }
        settle(frames = 10, sleepMs = 450)
        saveDecorViewPng(File(outDir, "reader.png"))

        // 3. Reader HUD (tap center of reading area)
        val decor = composeRule.activity.window.decorView
        tapCenter(decor)
        settle(frames = 8, sleepMs = 250)
        saveDecorViewPng(File(outDir, "reader-hud.png"))

        // 4. Layout Bottom Sheet
        composeRule.onNodeWithText("Layout").performClick()
        settle(frames = 8, sleepMs = 250)
        saveDecorViewPng(File(outDir, "reader-layout.png"))

        // 5. OPDS Catalogs
        activeTarget = ScreenShotTarget.CATALOGS
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Dracula", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        settle(frames = 10, sleepMs = 350)
        saveDecorViewPng(File(outDir, "catalogs.png"))

        // 6. Settings
        runBlocking {
            container.appPreferences.update { it.copy(koSyncAutoSync = true) }
        }
        activeTarget = ScreenShotTarget.SETTINGS
        settle(frames = 8, sleepMs = 250)
        saveDecorViewPng(File(outDir, "settings.png"))
    }

    private suspend fun seedBooksAndPrefs(container: AppContainer, seedDir: File): List<BookEntity> {
        val now = System.currentTimeMillis()
        container.appPreferences.update {
            it.copy(
                koSyncServerUrl = "https://sync.home.arpa",
                koSyncUsername = "raz",
                koSyncDeviceName = "Pixel 11 Pro XL",
                koSyncAutoSync = false,
            )
        }

        val epubFiles = seedDir.listFiles { f -> f.isFile && f.extension.equals("epub", true) }
            ?.sortedBy { it.name }
            .orEmpty()
        require(epubFiles.isNotEmpty()) { "No EPUBs found in $seedDir" }

        val preparedDir = File(composeRule.activity.cacheDir, "prepared-epubs").apply { mkdirs() }
        val imported = epubFiles.map { file ->
            val prepared = prepareEpubForRobolectric(file, File(preparedDir, file.name))
            container.libraryRepository.importFromUri(Uri.fromFile(prepared))
        }

        val dao = container.database.bookDao()
        imported.forEachIndexed { idx, book ->
            when {
                book.title.contains("Moby", ignoreCase = true) -> {
                    val (chapterIdx, charOffset) = findProseStart(container, book.fileUri, "Call me Ishmael")
                    dao.updateProgress(book.id, chapterIdx, charOffset, 0.38f, BookStatus.READING, now - 4 * 60_000L)
                    dao.updateSyncMeta(book.id, now - 12 * 60_000L, "Kobo Libra 2")
                }
                book.title.contains("Frankenstein", ignoreCase = true) -> {
                    dao.updateProgress(book.id, 2, 420, 0.64f, BookStatus.READING, now - 2 * 3_600_000L)
                    dao.updateSyncMeta(book.id, now - 2 * 3_600_000L, "Pixel 11 Pro XL")
                }
                book.title.contains("Pride", ignoreCase = true) -> {
                    dao.updateProgress(book.id, 1, 180, 0.19f, BookStatus.READING, now - 24 * 3_600_000L)
                }
                book.title.contains("Time Machine", ignoreCase = true) -> {
                    dao.updateProgress(book.id, 10, 0, 1.0f, BookStatus.FINISHED, now - 3 * 24 * 3_600_000L)
                    dao.updateSyncMeta(book.id, now - 3 * 24 * 3_600_000L, "Kobo Libra 2")
                }
                else -> {
                    dao.updateProgress(book.id, 0, 0, 0f, BookStatus.UNREAD, now - (idx + 5) * 24 * 3_600_000L)
                }
            }
        }

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse()
                .setHeader("Content-Type", "application/atom+xml; charset=utf-8")
                .setBody(buildCatalogFeedXml())
        }
        container.database.catalogDao().upsert(
            CatalogEntity(
                id = "cat-gutenberg",
                name = "Home Calibre",
                baseUrl = server.url("/opds").toString(),
                hasAuth = false,
                createdAt = now,
            ),
        )

        return container.libraryRepository.observeBooks(wtf.raz.noctu.library.LibraryFilter.ALL, "").first()
    }

    /**
     * Robolectric's native libjpeg crashes on certain progressive/subsampled JPEGs on NixOS.
     * Re-encode JPEG images inside a temporary EPUB copy as PNG so BitmapFactory uses libpng.
     */
    private fun prepareEpubForRobolectric(source: File, dest: File): File {
        ZipFile(source).use { zip ->
            ZipOutputStream(FileOutputStream(dest)).use { zos ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val raw = zip.getInputStream(entry).use { it.readBytes() }
                    val isJpeg = entry.name.endsWith(".jpg", true) || entry.name.endsWith(".jpeg", true)
                    val outBytes = if (isJpeg) {
                        val imageIo = Class.forName("javax.imageio.ImageIO")
                        val renderedImageClass = Class.forName("java.awt.image.RenderedImage")
                        val readMethod = imageIo.getMethod("read", java.io.InputStream::class.java)
                        val writeMethod = imageIo.getMethod(
                            "write",
                            renderedImageClass,
                            String::class.java,
                            java.io.OutputStream::class.java,
                        )
                        val img = readMethod.invoke(null, raw.inputStream())
                        if (img != null) {
                            val baos = java.io.ByteArrayOutputStream()
                            writeMethod.invoke(null, img, "png", baos)
                            baos.toByteArray()
                        } else {
                            raw
                        }
                    } else {
                        raw
                    }
                    zos.putNextEntry(ZipEntry(entry.name))
                    zos.write(outBytes)
                    zos.closeEntry()
                }
            }
        }
        return dest
    }

    private fun findProseStart(container: AppContainer, fileUri: String, needle: String): Pair<Int, Int> {
        container.bookStorage.openArchive(fileUri).use { archive ->
            val epub = EpubParser.parseBook(archive)
            for (i in epub.spine.indices) {
                val chapter = EpubParser.parseChapter(archive, epub.spine[i], i)
                val match = chapter.blocks.firstOrNull { block ->
                    block.plainText().contains(needle, ignoreCase = true)
                }
                if (match != null) return i to match.startCharOffset
            }
            return 0 to 0
        }
    }

    private fun buildCatalogFeedXml(): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <feed xmlns="http://www.w3.org/2005/Atom" xmlns:thr="http://purl.org/syndication/thread/1.0">
          <title>Home Calibre</title>
          <entry>
            <title>Recently Added</title>
            <link rel="subsection" href="/opds/recent" type="application/atom+xml;profile=opds-catalog" thr:count="142"/>
          </entry>
          <entry>
            <title>Science Fiction</title>
            <link rel="subsection" href="/opds/scifi" type="application/atom+xml;profile=opds-catalog" thr:count="38"/>
          </entry>
          <entry>
            <title>Philosophy</title>
            <link rel="subsection" href="/opds/philosophy" type="application/atom+xml;profile=opds-catalog" thr:count="24"/>
          </entry>
          <entry>
            <id>urn:gutenberg:2701</id>
            <title>Moby Dick; Or, The Whale</title>
            <author><name>Herman Melville</name></author>
            <published>1851</published>
            <link rel="http://opds-spec.org/acquisition" href="/books/moby-dick.epub" type="application/epub+zip" length="1420000"/>
          </entry>
          <entry>
            <id>urn:gutenberg:84</id>
            <title>Frankenstein; Or, The Modern Prometheus</title>
            <author><name>Mary Wollstonecraft Shelley</name></author>
            <published>1818</published>
            <link rel="http://opds-spec.org/acquisition" href="/books/frankenstein.epub" type="application/epub+zip" length="680000"/>
          </entry>
          <entry>
            <id>urn:gutenberg:345</id>
            <title>Dracula</title>
            <author><name>Bram Stoker</name></author>
            <published>1897</published>
            <link rel="http://opds-spec.org/acquisition" href="/books/dracula.epub" type="application/epub+zip" length="940000"/>
          </entry>
          <entry>
            <id>urn:gutenberg:11</id>
            <title>Alice's Adventures in Wonderland</title>
            <author><name>Lewis Carroll</name></author>
            <published>1865</published>
            <link rel="http://opds-spec.org/acquisition" href="/books/alice.epub" type="application/epub+zip" length="520000"/>
          </entry>
          <entry>
            <id>urn:gutenberg:1661</id>
            <title>The Adventures of Sherlock Holmes</title>
            <author><name>Arthur Conan Doyle</name></author>
            <published>1892</published>
            <link rel="http://opds-spec.org/acquisition" href="/books/sherlock.epub" type="application/epub+zip" length="780000"/>
          </entry>
        </feed>
    """.trimIndent()

    private fun tapCenter(decor: View) {
        composeRule.onNode(androidx.compose.ui.test.isRoot()).performTouchInput {
            click(Offset(decor.width / 2f, decor.height / 2f))
        }
    }

    private fun settle(frames: Int, sleepMs: Long) {
        Thread.sleep(sleepMs)
        repeat(frames) {
            composeRule.waitForIdle()
            Thread.sleep(40)
        }
    }

    private fun saveDecorViewPng(outFile: File) {
        val decor = composeRule.activity.window.decorView
        val width = decor.width.coerceAtLeast(1)
        val height = decor.height.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        composeRule.runOnUiThread {
            decor.draw(Canvas(bitmap))
        }
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        bitmap.recycle()
    }
}
