package wtf.raz.noctu.epub

import java.io.Closeable
import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Random-access reader over an unpacked/zipped EPUB container. */
interface EpubArchive : Closeable {
    fun readBytes(path: String): ByteArray?
    fun readText(path: String): String? = readBytes(path)?.toString(Charsets.UTF_8)
    fun hasEntry(path: String): Boolean
    fun entryNames(): List<String>
}

class ZipFileEpubArchive(file: File) : EpubArchive {
    private val zip = ZipFile(file)
    private val normalizedMap: Map<String, ZipEntry> by lazy {
        zip.entries().asSequence()
            .filterNot { it.isDirectory }
            .associateBy { it.name.trimStart('/') }
    }

    override fun readBytes(path: String): ByteArray? {
        val normalized = path.trimStart('/')
        val entry = zip.getEntry(normalized)
            ?: normalizedMap[normalized]
            ?: normalizedMap.entries.firstOrNull { it.key.equals(normalized, ignoreCase = true) }?.value
            ?: return null
        return zip.getInputStream(entry).use { it.readBytes() }
    }

    override fun hasEntry(path: String): Boolean {
        val normalized = path.trimStart('/')
        return zip.getEntry(normalized) != null ||
            normalizedMap.keys.any { it.equals(normalized, ignoreCase = true) }
    }

    override fun entryNames(): List<String> = normalizedMap.keys.toList()

    override fun close() {
        zip.close()
    }
}

object EpubPathUtils {
    /**
     * Resolves [relativeHref] relative to [baseFilePath] inside an EPUB archive,
     * stripping any `#fragment` and normalizing `.` / `..` segments.
     */
    fun resolveRelative(baseFilePath: String, relativeHref: String): String {
        val withoutFragment = relativeHref.substringBefore('#').substringBefore('?')
        val decoded = runCatching { URLDecoder.decode(withoutFragment.replace("+", "%2B"), "UTF-8") }
            .getOrDefault(withoutFragment)
        if (decoded.isBlank()) return baseFilePath.trimStart('/')

        val combined = if (decoded.startsWith('/')) {
            decoded.trimStart('/')
        } else {
            val baseDir = baseFilePath.trimStart('/').substringBeforeLast('/', "")
            if (baseDir.isEmpty()) decoded else "$baseDir/$decoded"
        }

        val stack = ArrayDeque<String>()
        for (segment in combined.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(segment)
            }
        }
        return stack.joinToString("/")
    }

    fun extractFragment(href: String): String? =
        href.substringAfter('#', "").takeIf { it.isNotEmpty() }
}
