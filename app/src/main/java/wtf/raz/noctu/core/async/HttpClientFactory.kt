package wtf.raz.noctu.core.async

import okhttp3.OkHttpClient
import wtf.raz.noctu.BuildConfig
import java.util.concurrent.TimeUnit

/** Shared OkHttpClient configuration for OPDS catalogs and kosync requests. */
object HttpClientFactory {
    fun create(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", "Noctu/${BuildConfig.VERSION_NAME} (Android)")
                .build()
            chain.proceed(request)
        }
        .build()
}
