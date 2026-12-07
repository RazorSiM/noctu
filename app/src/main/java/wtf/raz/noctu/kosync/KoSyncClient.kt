package wtf.raz.noctu.kosync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import wtf.raz.noctu.core.async.HttpFailure
import wtf.raz.noctu.core.async.awaitResponse
import wtf.raz.noctu.core.async.safeHttpOperation
import wtf.raz.noctu.core.util.md5Hex

/**
 * Pure-Kotlin KOReader Sync (`kosync`) REST client using cancellable OkHttp calls.
 */
class KoSyncClient(
    httpClient: OkHttpClient,
) {
    private val httpClient = httpClient.newBuilder().followRedirects(false).build()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun testAuth(
        serverUrl: String,
        username: String,
        passwordMd5: String,
    ): Result<Unit> = syncOperation("Sync authentication") {
        val base = normalizeBaseUrl(serverUrl)
        val url = "$base/users/auth"
        val req = Request.Builder()
            .url(url)
            .header("x-auth-user", username)
            .header("x-auth-key", passwordMd5)
            .header("Accept", "application/vnd.koreader.v1+json")
            .get()
            .build()

        httpClient.newCall(req).awaitResponse().use { resp ->
            if (!resp.isSuccessful) throw HttpFailure("Sync authentication failed (HTTP ${resp.code})")
        }
    }

    suspend fun pullProgress(
        serverUrl: String,
        username: String,
        passwordMd5: String,
        documentHash: String,
    ): Result<KoSyncRemoteProgress?> = syncOperation("Sync pull") {
        val base = normalizeBaseUrl(serverUrl)
        val url = "$base/syncs/progress/$documentHash"
        val req = Request.Builder()
            .url(url)
            .header("x-auth-user", username)
            .header("x-auth-key", passwordMd5)
            .header("Accept", "application/vnd.koreader.v1+json")
            .get()
            .build()

        httpClient.newCall(req).awaitResponse().use { resp ->
            if (resp.code == 404) return@use null
            if (!resp.isSuccessful) throw HttpFailure("Sync pull failed (HTTP ${resp.code})")
            val body = withContext(Dispatchers.IO) { resp.body?.string().orEmpty() }
            if (body.trim() == "{}") return@use null
            val remote = json.decodeFromString<KoSyncRemoteProgress>(body)
            if (remote.progress.isNullOrBlank() || remote.percentage?.isFinite() != true ||
                (remote.document != null && remote.document != documentHash)
            ) {
                throw HttpFailure("Sync pull returned invalid Reading Progress")
            }
            remote
        }
    }

    suspend fun pushProgress(
        serverUrl: String,
        username: String,
        passwordMd5: String,
        payload: KoSyncPushPayload,
    ): Result<KoSyncRemoteProgress?> = syncOperation("Sync upload") {
        val base = normalizeBaseUrl(serverUrl)
        val url = "$base/syncs/progress"
        val body = json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE)
        val req = Request.Builder()
            .url(url)
            .header("x-auth-user", username)
            .header("x-auth-key", passwordMd5)
            .header("Accept", "application/vnd.koreader.v1+json")
            .put(body)
            .build()

        httpClient.newCall(req).awaitResponse().use { resp ->
            if (!resp.isSuccessful) throw HttpFailure("Sync upload failed (HTTP ${resp.code})")
            // Some kosync servers return the stored record; others return only an
            // acknowledgement, which is sufficient to confirm the payload was accepted.
            val bodyText = try {
                withContext(Dispatchers.IO) { resp.body?.string().orEmpty() }
            } catch (error: CancellationException) {
                throw error
            } catch (_: java.io.IOException) {
                return@use null
            }
            runCatching { json.decodeFromString<KoSyncRemoteProgress>(bodyText) }
                .getOrNull()
                ?.takeIf {
                    it.timestamp != null && it.progress == payload.progress &&
                        it.device == payload.device && it.percentage?.isFinite() == true &&
                        (it.document == null || it.document == payload.document)
                }
        }
    }

    private suspend fun <T> syncOperation(operation: String, block: suspend () -> T): Result<T> = try {
        Result.success(safeHttpOperation(operation, block))
    } catch (ce: CancellationException) {
        throw ce
    } catch (error: HttpFailure) {
        Result.failure(error)
    }

    internal fun normalizeBaseUrl(raw: String): String {
        var normalized = raw.trim().trimEnd('/')
        val suffixes = listOf("/users/auth", "/users/create", "/syncs/progress")
        for (suffix in suffixes) {
            if (normalized.endsWith(suffix, ignoreCase = true)) {
                normalized = normalized.dropLast(suffix.length).trimEnd('/')
            }
        }
        return normalized
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun md5Password(rawPassword: String): String = md5Hex(rawPassword)
    }
}
