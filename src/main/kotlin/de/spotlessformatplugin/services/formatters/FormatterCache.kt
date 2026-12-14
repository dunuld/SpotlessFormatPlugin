package de.spotlessformatplugin.services.formatters

import com.intellij.openapi.diagnostic.Logger
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Identifies the state of a configuration file: its normalized absolute path, modification time and size. Used as
 * part of a cache key, so that cached formatters are rebuilt automatically when the file changes.
 */
internal data class FileStamp(val path: String, val lastModified: Long, val length: Long) {
    companion object {
        /** @return the stamp of [file], or `null` if it is not given or is not an existing regular file. */
        fun of(file: File?): FileStamp? {
            if (file == null || !file.isFile) return null
            val absolute = file.absoluteFile.normalize()
            return FileStamp(absolute.path, absolute.lastModified(), absolute.length())
        }
    }
}

/**
 * Small thread-safe LRU cache for formatter instances that are expensive to build (parsed Eclipse settings, import
 * order steps, Spotless formatters).
 *
 * - The key must contain everything the value depends on, including [FileStamp]s of the configuration files, so a
 *   changed file or changed settings simply lead to a new entry; outdated entries are evicted when the cache is full.
 * - A cached value is used by one thread at a time (Spotless steps initialize their state lazily without
 *   synchronization). Different keys can be used concurrently.
 * - Evicted values are closed once nobody uses them anymore; values are never closed after a single use.
 */
internal class FormatterCache<K : Any, V : AutoCloseable>(private val maxEntries: Int = DEFAULT_MAX_ENTRIES) : AutoCloseable {

    private class Entry<V : AutoCloseable>(val value: V) {
        /** Number of threads currently using the value. Guarded by the cache lock. */
        var users = 0

        /** Set once the entry has been removed from the cache. Guarded by the cache lock. */
        var evicted = false
    }

    private val lock = Any()
    private val entries = LinkedHashMap<K, Entry<V>>(16, 0.75f, true)
    private val createdCount = AtomicInteger()

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    /** Number of values created by this cache so far (for tests and diagnostics). */
    val creations: Int get() = createdCount.get()

    /** Number of values currently cached. */
    val size: Int get() = synchronized(lock) { entries.size }

    /**
     * Runs [action] with the value cached for [key], creating it with [create] if necessary. If [create] throws,
     * nothing is cached and the exception is propagated.
     */
    fun <R> use(key: K, create: () -> V, action: (V) -> R): R {
        val entry = acquire(key, create)
        try {
            return synchronized(entry) { action(entry.value) }
        } finally {
            release(entry)
        }
    }

    /** Removes all entries; values in use are closed when their last user is done. */
    fun clear() {
        val toClose = mutableListOf<V>()
        synchronized(lock) {
            entries.values.forEach { evict(it, toClose) }
            entries.clear()
        }
        toClose.forEach(::closeQuietly)
    }

    override fun close() = clear()

    private fun acquire(key: K, create: () -> V): Entry<V> {
        synchronized(lock) {
            entries[key]?.let {
                it.users++
                return it
            }
        }

        // Create outside the lock, so slow creation for one key does not block other keys.
        val created = Entry(create())
        createdCount.incrementAndGet()

        val toClose = mutableListOf<V>()
        val result = synchronized(lock) {
            val existing = entries[key]
            val entry = if (existing != null) {
                // Another thread was faster; use its value and drop ours.
                toClose += created.value
                existing
            } else {
                entries[key] = created
                val iterator = entries.values.iterator()
                while (entries.size > maxEntries && iterator.hasNext()) {
                    val eldest = iterator.next()
                    if (eldest === created) continue
                    iterator.remove()
                    evict(eldest, toClose)
                }
                created
            }
            entry.users++
            entry
        }
        toClose.forEach(::closeQuietly)
        return result
    }

    private fun release(entry: Entry<V>) {
        val close = synchronized(lock) {
            entry.users--
            entry.evicted && entry.users == 0
        }
        if (close) closeQuietly(entry.value)
    }

    /** Must be called with the cache lock held. Values that are not in use are added to [toClose]. */
    private fun evict(entry: Entry<V>, toClose: MutableList<V>) {
        entry.evicted = true
        if (entry.users == 0) toClose += entry.value
    }

    private fun closeQuietly(value: V) {
        try {
            value.close()
        } catch (e: Exception) {
            LOG.warn("Failed to close cached formatter", e)
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 8
        private val LOG = Logger.getInstance(FormatterCache::class.java)
    }
}
