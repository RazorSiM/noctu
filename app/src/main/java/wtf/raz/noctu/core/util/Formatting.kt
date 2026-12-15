package wtf.raz.noctu.core.util

import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal fun ByteArray.toHexString(): String =
    joinToString(separator = "") { "%02x".format(it) }

internal fun md5Hex(input: String): String =
    MessageDigest.getInstance("MD5")
        .digest(input.toByteArray(Charsets.UTF_8))
        .toHexString()

internal fun sha256Hex(input: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(input.toByteArray(Charsets.UTF_8))
        .toHexString()

internal fun formatRelativeAge(
    timestampMs: Long,
    nowMs: Long = System.currentTimeMillis(),
): String {
    val deltaMs = (nowMs - timestampMs).coerceAtLeast(0L)
    val mins = TimeUnit.MILLISECONDS.toMinutes(deltaMs)
    return when {
        mins < 1 -> "just now"
        mins < 60 -> "${mins}m ago"
        mins < 24 * 60 -> "${mins / 60}h ago"
        else -> "${mins / (24 * 60)}d ago"
    }
}

internal fun formatRemoteTimestamp(tsSeconds: Long?): String {
    if (tsSeconds == null || tsSeconds <= 0L) return "just now"
    val tsMs = if (tsSeconds < 10_000_000_000L) tsSeconds * 1000L else tsSeconds
    return formatRelativeAge(tsMs)
}

internal fun formatSeriesBadge(series: String?, index: Float?): String? {
    val cleanSeries = series?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (index == null || !index.isFinite() || index <= 0f) return cleanSeries
    val indexStr = if (index % 1f == 0f) index.toInt().toString() else index.toString().trimEnd('0').trimEnd('.')
    return "$cleanSeries · #$indexStr"
}
