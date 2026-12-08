package wtf.raz.noctu.opds

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import wtf.raz.noctu.core.async.awaitResponse
import wtf.raz.noctu.core.async.safeHttpOperation

/** Cancellable OkHttp client for OPDS 1.2 & 2.0 feeds and OpenSearch templates. */
class OpdsClient(
    httpClient: OkHttpClient,
) {
    private val httpClient = httpClient.forCatalogRequests()

    private data class FetchResult(
        val body: String,
        val contentType: String?,
        val finalUrl: String,
    )

    suspend fun fetchFeed(
        url: String,
        basicAuth: CatalogAuth? = null,
    ): OpdsFeed = safeHttpOperation("Catalog browse") {
        val result = executeGet(url, basicAuth, "Catalog browse")
        withContext(Dispatchers.Default) {
            OpdsParser.parse(body = result.body, baseUrl = result.finalUrl, contentType = result.contentType)
        }
    }

    suspend fun search(
        searchUrl: String,
        query: String,
        basicAuth: CatalogAuth? = null,
    ): OpdsFeed = safeHttpOperation("Catalog search") {
        val resolvedTemplate = if (searchUrl.contains("{searchTerms}")) {
            searchUrl
        } else {
            val desc = executeGet(searchUrl, basicAuth, "Catalog search descriptor")
            if (desc.contentType?.contains("opensearch", ignoreCase = true) == true ||
                desc.body.contains("OpenSearchDescription", ignoreCase = true)
            ) {
                OpdsParser.extractOpenSearchTemplate(desc.body, desc.finalUrl) ?: searchUrl
            } else {
                searchUrl
            }
        }
        val finalUrl = OpdsParser.buildSearchUrl(resolvedTemplate, query)
        val result = executeGet(finalUrl, basicAuth, "Catalog search")
        withContext(Dispatchers.Default) {
            OpdsParser.parse(result.body, result.finalUrl, result.contentType)
        }
    }

    suspend fun fetchCoverBytes(
        url: String,
        basicAuth: CatalogAuth? = null,
    ): ByteArray? = runCatching {
        val request = Request.Builder()
            .url(url)
            .tag(CatalogAuth::class.java, basicAuth)
            .header("Accept", "image/*,*/*;q=0.8")
            .build()
        httpClient.newCall(request).awaitResponse().use { resp ->
            if (!resp.isSuccessful) return@use null
            val body = resp.body ?: return@use null
            val len = body.contentLength()
            if (len > MAX_COVER_BYTES) return@use null
            withContext(Dispatchers.IO) {
                val bytes = body.bytes()
                if (bytes.size <= MAX_COVER_BYTES) bytes else null
            }
        }
    }.getOrNull()

    private suspend fun executeGet(
        url: String,
        basicAuth: CatalogAuth?,
        operation: String,
    ): FetchResult {
        val builder = Request.Builder()
            .url(url)
            .tag(CatalogAuth::class.java, basicAuth)
            .header(
                "Accept",
                "application/atom+xml, application/opds+json, application/xml, text/xml, application/json;q=0.9, */*;q=0.5",
            )
        val response = httpClient.newCall(builder.build()).awaitResponse()
        return response.use { resp ->
            resp.requireCatalogSuccess(operation)
            val contentType = resp.header("Content-Type")
            val finalUrl = resp.request.url.toString()
            val text = withContext(Dispatchers.IO) {
                resp.body?.string().orEmpty()
            }
            FetchResult(body = text, contentType = contentType, finalUrl = finalUrl)
        }
    }

    private companion object {
        const val MAX_COVER_BYTES = 2 * 1024 * 1024
    }
}
