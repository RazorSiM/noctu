package wtf.raz.noctu.epub

import wtf.raz.noctu.core.util.md5Hex
import wtf.raz.noctu.core.util.toHexString
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Computes KOReader-compatible document hashes for `kosync`.
 *
 * `partialMd5` samples 1024-byte chunks at offsets `0, 1024, 4096, 16384, ...`
 * matching KOReader's LuaJIT `util.partialMD5` (`for i = -1, 10 do lshift(1024, 2 * i)`).
 */
object KoSyncHasher {
    private const val CHUNK_SIZE = 1024

    fun partialMd5(file: File): String {
        RandomAccessFile(file, "r").use { raf ->
            return partialMd5(fileLength = raf.length()) { offset, dest ->
                raf.seek(offset)
                raf.read(dest, 0, dest.size)
            }
        }
    }

    fun partialMd5(
        fileLength: Long,
        readAt: (offset: Long, buffer: ByteArray) -> Int,
    ): String {
        val digest = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(CHUNK_SIZE)

        for (i in -1..10) {
            val offset = if (i == -1) 0L else (CHUNK_SIZE.toLong() shl (2 * i))
            if (offset >= fileLength) break
            val read = readAt(offset, buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }

        return digest.digest().toHexString()
    }

    fun filenameMd5(fileName: String): String = md5Hex(fileName)
}
