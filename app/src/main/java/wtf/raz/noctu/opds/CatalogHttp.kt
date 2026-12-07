package wtf.raz.noctu.opds

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import wtf.raz.noctu.core.async.HttpFailure

class CatalogAuth(baseUrl: String, username: String? = null, password: String = "") {
    private val origin = baseUrl.toHttpUrlOrNull()
    internal val authorization = username?.takeIf(String::isNotBlank)?.let { Credentials.basic(it, password) }

    internal fun allows(url: HttpUrl): Boolean =
        origin != null && origin.scheme == url.scheme && origin.host == url.host && origin.port == url.port
}

internal fun OkHttpClient.forCatalogRequests(): OkHttpClient = newBuilder()
    .addNetworkInterceptor { chain ->
        val request = chain.request()
        val auth = request.tag(CatalogAuth::class.java)
        val scoped = request.newBuilder().removeHeader("Authorization")
        if (auth?.authorization != null && auth.allows(request.url)) {
            scoped.header("Authorization", auth.authorization)
        }
        chain.proceed(scoped.build())
    }
    .build()

internal fun Response.requireCatalogSuccess(operation: String) {
    if (isSuccessful) return
    val auth = request.tag(CatalogAuth::class.java)
    val detail = when {
        code != 401 && code != 403 -> ""
        auth != null && !auth.allows(request.url) ->
            ". This link requires access on a different origin. Catalog credentials only apply to the configured origin."
        else -> ". Check the Catalog credentials and permissions."
    }
    throw HttpFailure("$operation failed (HTTP $code)$detail")
}
