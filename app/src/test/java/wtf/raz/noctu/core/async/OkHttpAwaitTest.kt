package wtf.raz.noctu.core.async

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class OkHttpAwaitTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder()
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun awaitResponseReturnsBodyOnSuccess() = runBlocking {
        server.enqueue(MockResponse().setBody("ok-payload"))
        val call = client.newCall(Request.Builder().url(server.url("/ping")).build())

        call.awaitResponse().use { response ->
            assertEquals(200, response.code)
            assertEquals("ok-payload", response.body?.string())
        }
    }

    @Test
    fun cancellingCoroutineCancelsInFlightHttpCall() = runBlocking {
        server.enqueue(
            MockResponse()
                .setBody("slow-payload")
                .setHeadersDelay(5, TimeUnit.SECONDS),
        )
        val call = client.newCall(Request.Builder().url(server.url("/slow")).build())
        var cancelled = false

        val job = launch(Dispatchers.IO) {
            try {
                call.awaitResponse().close()
            } catch (_: CancellationException) {
                cancelled = true
            }
        }

        delay(100)
        job.cancel()
        job.join()

        assertTrue(call.isCanceled() || cancelled)
    }
}
