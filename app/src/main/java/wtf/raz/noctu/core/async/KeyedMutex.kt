package wtf.raz.noctu.core.async

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Reference-counted per-key mutex ensuring operations on the same key execute serially
 * while unrelated keys proceed concurrently, without leaking lock entries over time.
 */
class KeyedMutex<K : Any> {
    private class Entry(
        val mutex: Mutex = Mutex(),
        var waiters: Int = 0,
    )

    private val guard = Mutex()
    private val entries = HashMap<K, Entry>()

    suspend fun <T> withLock(key: K, block: suspend () -> T): T {
        val entry = guard.withLock {
            entries.getOrPut(key) { Entry() }.also { it.waiters++ }
        }
        return try {
            entry.mutex.withLock { block() }
        } finally {
            withContext(NonCancellable) {
                guard.withLock {
                    entry.waiters--
                    if (entry.waiters == 0) {
                        entries.remove(key)
                    }
                }
            }
        }
    }

    internal suspend fun activeEntryCount(): Int = guard.withLock { entries.size }
}
