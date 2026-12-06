package mc.xalitoria.chat.paper.concurrent

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** Serializes callers per key; different keys never block each other. Idle entries are evicted once unlocked. */
class KeyedMutex<K : Any> {
    private class Entry {
        val mutex = Mutex()
        var refs = 0
    }

    private val mutexes = ConcurrentHashMap<K, Entry>()

    suspend fun <T> withLock(key: K, block: suspend () -> T): T {
        val entry = mutexes.compute(key) { _, existing ->
            (existing ?: Entry()).also { it.refs++ }
        }!!
        try {
            return entry.mutex.withLock { block() }
        } finally {
            mutexes.computeIfPresent(key) { _, existing ->
                if (--existing.refs <= 0) null else existing
            }
        }
    }
}
