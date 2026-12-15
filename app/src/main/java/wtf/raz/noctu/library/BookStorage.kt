package wtf.raz.noctu.library

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import wtf.raz.noctu.core.util.md5Hex
import wtf.raz.noctu.core.util.toHexString
import wtf.raz.noctu.epub.EpubArchive
import wtf.raz.noctu.epub.EpubBook
import wtf.raz.noctu.epub.EpubParser
import wtf.raz.noctu.epub.KoSyncHasher
import wtf.raz.noctu.epub.ZipFileEpubArchive
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

data class ImportedEpubMetadata(
    val id: String,
    val fileUri: String,
    val title: String,
    val author: String,
    val coverPath: String?,
    val partialMd5: String,
    val filenameHash: String,
    val totalCharLength: Long,
    val contentSha256: String? = null,
    val series: String? = null,
    val seriesIndex: Float? = null,
)

/** Manages app-owned EPUB storage, extracted cover thumbnails, custom fonts, and SAF archive caching. */
class BookStorage(
    private val context: Context,
) {
    private val booksDir: File
        get() = File(context.filesDir, "books").apply { mkdirs() }

    private val coversDir: File
        get() = File(context.filesDir, "covers").apply { mkdirs() }

    private val fontsDir: File
        get() = File(context.filesDir, "fonts").apply { mkdirs() }

    private val safCacheDir: File
        get() = File(context.cacheDir, "saf_open").apply { mkdirs() }

    fun openArchive(fileUri: String): EpubArchive {
        if (!fileUri.startsWith("content://")) {
            val file = if (fileUri.startsWith("file:")) {
                File(Uri.parse(fileUri).path!!)
            } else {
                File(fileUri)
            }
            return ZipFileEpubArchive(file)
        }

        val uri = Uri.parse(fileUri)
        val cachedFile = safCacheFile(fileUri)
        if (cachedFile.exists() && !canReadLinkedEpub(uri)) {
            cachedFile.delete()
            error("Cannot open Linked Folder EPUB")
        }
        if (!cachedFile.exists() || cachedFile.length() == 0L) {
            pruneSafCache(maxKeep = 2)
            val tmp = File(safCacheDir, "${cachedFile.name}.${UUID.randomUUID()}.part")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output) }
                } ?: error("Cannot open SAF EPUB URI: $fileUri")
                if (!tmp.renameTo(cachedFile)) {
                    tmp.copyTo(cachedFile, overwrite = true)
                    tmp.delete()
                }
            } catch (t: Throwable) {
                tmp.delete()
                throw t
            }
        }
        return ZipFileEpubArchive(cachedFile)
    }

    fun importManagedEpub(sourceUri: Uri): ImportedEpubMetadata {
        val displayName = queryDisplayName(sourceUri) ?: "book.epub"
        val id = UUID.randomUUID().toString()
        val partFile = File(booksDir, "$id.epub.part")
        try {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(partFile).use { output -> input.copyTo(output) }
            } ?: error("Unable to open EPUB stream from $sourceUri")
            return finalizeManagedFile(id = id, stagedFile = partFile, originalFileName = displayName)
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        }
    }

    fun finalizeManagedFile(
        id: String = UUID.randomUUID().toString(),
        stagedFile: File,
        originalFileName: String,
    ): ImportedEpubMetadata {
        val destFile = File(booksDir, "$id.epub")
        val summary = parseEpubSummary(stagedFile, id)
        val partialMd5 = KoSyncHasher.partialMd5(stagedFile)
        val filenameHash = KoSyncHasher.filenameMd5(originalFileName)

        if (!stagedFile.renameTo(destFile)) {
            stagedFile.copyTo(destFile, overwrite = true)
            stagedFile.delete()
        }

        val meta = summary.book.metadata
        return ImportedEpubMetadata(
            id = id,
            fileUri = Uri.fromFile(destFile).toString(),
            title = meta.title,
            author = meta.authorDisplay,
            coverPath = summary.coverPath,
            partialMd5 = partialMd5,
            filenameHash = filenameHash,
            totalCharLength = summary.totalChars,
            series = meta.series,
            seriesIndex = meta.seriesIndex,
        )
    }

    fun inspectLinkedEpub(uri: Uri, displayName: String): ImportedEpubMetadata {
        val id = UUID.randomUUID().toString()
        val tmp = File(safCacheDir, "scan_${UUID.randomUUID()}.epub")
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmp).use { output -> input.copyTo(output) }
            } ?: error("Unable to read linked EPUB: $uri")

            val summary = parseEpubSummary(tmp, id)
            val meta = summary.book.metadata
            ImportedEpubMetadata(
                id = id,
                fileUri = uri.toString(),
                title = meta.title,
                author = meta.authorDisplay,
                coverPath = summary.coverPath,
                partialMd5 = KoSyncHasher.partialMd5(tmp),
                filenameHash = KoSyncHasher.filenameMd5(displayName),
                totalCharLength = summary.totalChars,
                contentSha256 = sha256File(tmp),
                series = meta.series,
                seriesIndex = meta.seriesIndex,
            )
        } finally {
            tmp.delete()
        }
    }

    private data class ParsedEpubSummary(
        val book: EpubBook,
        val totalChars: Long,
        val coverPath: String?,
    )

    private fun parseEpubSummary(file: File, bookId: String): ParsedEpubSummary {
        ZipFileEpubArchive(file).use { archive ->
            val book = EpubParser.parseBook(archive)
            val totalChars = EpubParser.estimateChapterCharLengths(archive, book.spine)
                .sumOf { it.toLong() }
                .coerceAtLeast(1L)
            val coverPath = book.metadata.coverHref?.let { href ->
                archive.readBytes(href)?.takeIf { it.isNotEmpty() }?.let { saveDownsampledCover(bookId, it) }
            }
            return ParsedEpubSummary(book = book, totalChars = totalChars, coverPath = coverPath)
        }
    }

    private fun sha256File(file: File): String = file.inputStream().buffered().use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val size = input.read(buffer)
            if (size < 0) break
            digest.update(buffer, 0, size)
        }
        digest.digest().toHexString()
    }

    fun canReadLinkedEpub(uri: Uri): Boolean =
        context.contentResolver.openInputStream(uri)?.use { it.read() >= 0 } ?: false

    fun invalidateLinkedCache(fileUri: String) {
        safCacheFile(fileUri).delete()
    }

    private fun safCacheFile(fileUri: String) = File(safCacheDir, "${md5Hex(fileUri)}.epub")

    fun importCustomFont(sourceUri: Uri): File {
        val rawName = queryDisplayName(sourceUri) ?: "CustomFont.ttf"
        val safeName = rawName.replace(SAFE_FILENAME_REGEX, "_")
        val dest = File(fontsDir, safeName)
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        } ?: error("Cannot read font URI: $sourceUri")
        return dest
    }

    fun listCustomFonts(): List<File> =
        fontsDir.listFiles { file ->
            file.isFile && (file.extension.equals("ttf", true) || file.extension.equals("otf", true))
        }?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun deleteCustomFont(file: File): Boolean = file.delete()

    fun deleteManagedFiles(fileUri: String, coverPath: String?) {
        if (!fileUri.startsWith("content://")) {
            val file = if (fileUri.startsWith("file:")) File(Uri.parse(fileUri).path!!) else File(fileUri)
            if (file.exists()) file.delete()
        }
        if (!coverPath.isNullOrBlank()) {
            val cover = File(coverPath)
            if (cover.exists()) cover.delete()
        }
    }

    fun managedStorageSizeBytes(): Long =
        (booksDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }) +
            (coversDir.walkTopDown().filter { it.isFile }.sumOf { it.length() })

    fun createStagedFile(name: String): File = File(booksDir, name)

    fun decodeCoverBitmap(coverPath: String?): Bitmap? {
        if (coverPath.isNullOrBlank()) return null
        val file = File(coverPath)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.absolutePath)
    }

    private fun saveDownsampledCover(bookId: String, bytes: ByteArray): String? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

        var sample = 1
        while (opts.outWidth / sample > 360 || opts.outHeight / sample > 540) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
        return try {
            val outFile = File(coversDir, "$bookId.jpg")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 86, fos)
            }
            outFile.absolutePath
        } finally {
            bitmap.recycle()
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }

    private fun pruneSafCache(maxKeep: Int) {
        val files = safCacheDir.listFiles { f -> f.isFile && f.extension == "epub" }
            ?.sortedByDescending { it.lastModified() } ?: return
        files.drop(maxKeep).forEach { it.delete() }
    }

    private companion object {
        val SAFE_FILENAME_REGEX = Regex("[^A-Za-z0-9._-]")
    }
}

internal fun Context.takePersistableTreePermission(treeUri: Uri) {
    val readWriteFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    runCatching {
        contentResolver.takePersistableUriPermission(treeUri, readWriteFlags)
    }.onFailure {
        runCatching {
            contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
