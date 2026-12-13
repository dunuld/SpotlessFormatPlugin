package de.spotlessformatplugin.services

import java.util.concurrent.TimeUnit

/**
 * Decides whether a problem notification should be shown, so that a broken configuration does not produce a balloon on
 * every save. A notification with the same key is shown again only
 * - after [reset] (a successful formatting run or a settings change),
 * - after the [context] passed to [shouldShow] changed (e.g. a fingerprint of the settings), or
 * - after [cooldownMillis] have passed since it was last shown.
 *
 * Thread-safe: formatters report problems from background threads.
 */
class NotificationDeduplicator(
    private val cooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val lastShown = HashMap<String, Long>()
    private var lastContext: String? = null

    /** Returns `true` if the notification with this [key] should be shown now and records it as shown. */
    @Synchronized
    fun shouldShow(key: String, context: String? = null): Boolean {
        if (context != null && context != lastContext) {
            lastShown.clear()
            lastContext = context
        }
        val now = clock()
        val last = lastShown[key]
        if (last != null && now - last < cooldownMillis) return false
        lastShown[key] = now
        return true
    }

    /** Forgets all shown notifications, so the next occurrence of every problem is shown again. */
    @Synchronized
    fun reset() {
        lastShown.clear()
    }

    companion object {
        val DEFAULT_COOLDOWN_MILLIS: Long = TimeUnit.MINUTES.toMillis(10)
    }
}
