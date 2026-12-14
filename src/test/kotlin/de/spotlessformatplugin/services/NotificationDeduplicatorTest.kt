package de.spotlessformatplugin.services

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class NotificationDeduplicatorTest {

    private var now = 0L
    private val deduplicator = NotificationDeduplicator(cooldownMillis = 1_000) { now }

    @Test
    fun identicalProblemIsShownOnlyOnce() {
        assertTrue(deduplicator.shouldShow("missing xml"))
        assertFalse(deduplicator.shouldShow("missing xml"))
        assertFalse(deduplicator.shouldShow("missing xml"))
    }

    @Test
    fun differentProblemsAreShown() {
        assertTrue(deduplicator.shouldShow("missing xml"))
        assertTrue(deduplicator.shouldShow("missing import order"))
        assertFalse(deduplicator.shouldShow("missing xml"))
    }

    @Test
    fun resetShowsProblemsAgain() {
        assertTrue(deduplicator.shouldShow("missing xml"))
        deduplicator.reset()
        assertTrue(deduplicator.shouldShow("missing xml"))
        assertFalse(deduplicator.shouldShow("missing xml"))
    }

    @Test
    fun problemIsShownAgainAfterCooldown() {
        assertTrue(deduplicator.shouldShow("missing xml"))
        now = 999
        assertFalse(deduplicator.shouldShow("missing xml"))
        now = 1_000
        assertTrue(deduplicator.shouldShow("missing xml"))
        now = 1_500
        assertFalse(deduplicator.shouldShow("missing xml"))
    }

    @Test
    fun changedContextShowsProblemsAgain() {
        assertTrue(deduplicator.shouldShow("missing xml", "settings v1"))
        assertFalse(deduplicator.shouldShow("missing xml", "settings v1"))
        assertTrue(deduplicator.shouldShow("missing xml", "settings v2"))
        assertFalse(deduplicator.shouldShow("missing xml", "settings v2"))
        // Without a context, the last known context is kept.
        assertFalse(deduplicator.shouldShow("missing xml"))
    }

    @Test
    fun concurrentReportsShowTheProblemOnlyOnce() {
        val threads = 16
        val shown = AtomicInteger()
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(threads)
        try {
            repeat(threads) {
                executor.execute {
                    start.await()
                    repeat(100) { if (deduplicator.shouldShow("missing xml")) shown.incrementAndGet() }
                }
            }
            start.countDown()
        } finally {
            executor.shutdown()
            assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS))
        }
        assertEquals(1, shown.get())
    }
}
