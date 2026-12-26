package tv.streambert

import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

// Call only on a worker thread. Requests for the same key share one fetch.
// Unrelated requests never wait for network I/O while holding the cache lock.
internal class MetadataCache<K,V>(private val capacity: Int, private val ttlMs: Long,
    private val now: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private data class Hit<V>(val data: V, val saved: Long)
    private val values = object : LinkedHashMap<K,Hit<V>>(capacity,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K,Hit<V>>?) = size > capacity
    }
    private val running = mutableMapOf<K,FutureTask<V>>()

    fun get(key: K, load: () -> V): V {
        val task = synchronized(this) {
            val hit = values[key]
            if (hit != null && now() - hit.saved < ttlMs) return hit.data
            running.getOrPut(key) {
                FutureTask {
                    try {
                        load().also { value -> synchronized(this) { values[key] = Hit(value,now()) } }
                    } finally {
                        synchronized(this) { running.remove(key) }
                    }
                }
            }
        }
        task.run() // FutureTask executes only once, even with concurrent callers.
        return try { task.get() } catch (e: ExecutionException) { throw e.cause ?: e }
    }
}
