package wtf.raz.noctu.epub

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class KoSyncHasherTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun partialMd5MatchesReferenceSparseOffsets() {
        val sizes = listOf(512, 40_000, 1_500_000)
        for (size in sizes) {
            val bytes = ByteArray(size) { ((it * 31 + 7) and 0xFF).toByte() }
            val file = tempFolder.newFile("sample-$size.epub")
            file.writeBytes(bytes)

            val expected = referencePartialMd5(bytes)
            val actual = KoSyncHasher.partialMd5(file)
            assertEquals("Mismatch for size=$size", expected, actual)
        }
    }

    @Test
    fun filenameMd5MatchesStandardUtf8Md5() {
        val expected = MessageDigest.getInstance("MD5")
            .digest("Piranesi.epub".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, KoSyncHasher.filenameMd5("Piranesi.epub"))
    }

    private fun referencePartialMd5(data: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5")
        val offsets = listOf(0, 1024, 4096, 16384, 65536, 262144, 1048576, 4194304)
        for (offset in offsets) {
            if (offset >= data.size) break
            val len = minOf(1024, data.size - offset)
            digest.update(data, offset, len)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
