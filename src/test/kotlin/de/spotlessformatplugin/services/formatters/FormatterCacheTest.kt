package de.spotlessformatplugin.services.formatters

import junit.framework.TestCase
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class FormatterCacheTest : TestCase() {

    private class Resource(val id: Int) : AutoCloseable {
        @Volatile
        var closed = false

        override fun close() {
            closed = true
        }
    }

    private val ids = AtomicInteger()
    private fun create() = Resource(ids.incrementAndGet())

    fun testReusesValueForSameKey() {
        val cache = FormatterCache<String, Resource>()
        val first = cache.use("a", ::create) { it }
        val second = cache.use("a", ::create) { it }

        assertSame(first, second)
        assertEquals(1, cache.creations)
        assertFalse("cached values must not be closed after use", first.closed)
    }

    fun testCreatesNewValueForDifferentKey() {
        val cache = FormatterCache<String, Resource>()
        val a = cache.use("a", ::create) { it }
        val b = cache.use("b", ::create) { it }

        assertNotSame(a, b)
        assertEquals(2, cache.creations)
    }

    fun testEvictsAndClosesLeastRecentlyUsedValue() {
        val cache = FormatterCache<String, Resource>(maxEntries = 2)
        val a = cache.use("a", ::create) { it }
        val b = cache.use("b", ::create) { it }
        cache.use("a", ::create) { it } // a is now more recently used than b
        cache.use("c", ::create) { it }

        assertEquals(2, cache.size)
        assertTrue(b.closed)
        assertFalse(a.closed)
        assertSame(a, cache.use("a", ::create) { it })
    }

    fun testValueInUseIsClosedOnlyAfterLastUse() {
        val cache = FormatterCache<String, Resource>(maxEntries = 1)
        val inUse = cache.use("a", ::create) { a ->
            cache.use("b", ::create) { } // evicts "a" while it is used
            assertFalse("a value must not be closed while in use", a.closed)
            a
        }
        assertTrue(inUse.closed)
    }

    fun testFailedCreationIsNotCached() {
        val cache = FormatterCache<String, Resource>()
        try {
            cache.use("a", { throw IllegalStateException("boom") }) { it }
            fail("exception expected")
        } catch (_: IllegalStateException) {
        }
        assertEquals(0, cache.size)
        assertNotNull(cache.use("a", ::create) { it })
    }

    fun testClearClosesAllValues() {
        val cache = FormatterCache<String, Resource>()
        val a = cache.use("a", ::create) { it }
        val b = cache.use("b", ::create) { it }
        cache.close()

        assertTrue(a.closed && b.closed)
        assertEquals(0, cache.size)
    }

    fun testConcurrentUseOfSameKeyIsSerializedAndShared() {
        val cache = FormatterCache<String, Resource>()
        val threads = 8
        val executor = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val active = AtomicInteger()
        val maxActive = AtomicInteger()
        try {
            val futures = (1..threads * 4).map {
                executor.submit<Resource> {
                    start.await()
                    cache.use("a", ::create) { value ->
                        maxActive.accumulateAndGet(active.incrementAndGet()) { a, b -> maxOf(a, b) }
                        Thread.sleep(1)
                        active.decrementAndGet()
                        value
                    }
                }
            }
            start.countDown()
            val values = futures.map { it.get(30, TimeUnit.SECONDS) }.toSet()

            assertEquals("all threads must share the cached value", 1, values.size)
            assertEquals("a value must be used by one thread at a time", 1, maxActive.get())
            assertFalse(values.single().closed)
            assertEquals(1, cache.size)
        } finally {
            executor.shutdownNow()
        }
    }

    fun testFileStampChangesWhenFileChanges() {
        val dir = Files.createTempDirectory("spotlessStamp").toFile()
        try {
            val file = File(dir, "formatter.xml")
            assertNull(FileStamp.of(file))
            assertNull(FileStamp.of(null))
            assertNull(FileStamp.of(dir))

            file.writeText("a")
            assertTrue(file.setLastModified(1_000_000L))
            val first = FileStamp.of(file)
            assertEquals(first, FileStamp.of(File(dir, "./formatter.xml")))

            assertTrue(file.setLastModified(2_000_000L))
            assertFalse(first == FileStamp.of(file))

            file.writeText("ab")
            assertTrue(file.setLastModified(1_000_000L))
            assertFalse("size is part of the stamp", first == FileStamp.of(file))
        } finally {
            dir.deleteRecursively()
        }
    }
}
