package wtf.raz.noctu.core.async

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class KeyedMutexTest {
    @Test
    fun sameKeySerializesAndCleansUpAfterCompletion() = runBlocking {
        val keyedMutex = KeyedMutex<String>()
        val inFlight = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)

        val jobs = (1..8).map {
            async {
                keyedMutex.withLock("book-1") {
                    val current = inFlight.incrementAndGet()
                    maxConcurrent.updateAndGet { prev -> maxOf(prev, current) }
                    delay(15)
                    inFlight.decrementAndGet()
                }
            }
        }
        jobs.forEach { it.await() }

        assertEquals(1, maxConcurrent.get())
        assertEquals(0, keyedMutex.activeEntryCount())
    }

    @Test
    fun distinctKeysRunConcurrently() = runBlocking {
        val keyedMutex = KeyedMutex<String>()
        val firstEntered = CompletableDeferred<Unit>()
        val secondEntered = CompletableDeferred<Unit>()

        val jobA = async {
            keyedMutex.withLock("book-a") {
                firstEntered.complete(Unit)
                secondEntered.await()
            }
        }
        val jobB = async {
            firstEntered.await()
            keyedMutex.withLock("book-b") {
                secondEntered.complete(Unit)
            }
        }

        jobA.await()
        jobB.await()
        assertTrue(firstEntered.isCompleted && secondEntered.isCompleted)
        assertEquals(0, keyedMutex.activeEntryCount())
    }

    @Test
    fun cancellingWaiterDoesNotLeakMutexEntry() = runBlocking {
        val keyedMutex = KeyedMutex<String>()
        val lockHeld = CompletableDeferred<Unit>()
        val releaseLock = CompletableDeferred<Unit>()

        val holder = async {
            keyedMutex.withLock("book-cancel") {
                lockHeld.complete(Unit)
                releaseLock.await()
            }
        }
        lockHeld.await()

        val waiter = async {
            keyedMutex.withLock("book-cancel") { }
        }
        delay(20)
        waiter.cancelAndJoin()
        releaseLock.complete(Unit)
        holder.await()

        assertEquals(0, keyedMutex.activeEntryCount())
    }
}
