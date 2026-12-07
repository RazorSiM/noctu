package wtf.raz.noctu.core.async

import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.net.SocketTimeoutException

/** Safe to show to users. Never attaches an exception containing request or response data. */
internal class HttpFailure(message: String) : IOException(message)

internal suspend fun <T> safeHttpOperation(operation: String, block: suspend () -> T): T = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (error: HttpFailure) {
    throw error
} catch (_: SocketTimeoutException) {
    throw HttpFailure("$operation timed out")
} catch (_: IOException) {
    throw HttpFailure("$operation failed due to a network or file I/O error")
} catch (_: Exception) {
    throw HttpFailure("$operation failed due to an invalid URL, credentials, or response")
}
