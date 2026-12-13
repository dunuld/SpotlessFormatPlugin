package de.spotlessformatplugin.services

import com.intellij.notification.NotificationType
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.JDOMUtil
import com.intellij.util.messages.Topic
import com.intellij.util.xmlb.XmlSerializer
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import java.util.concurrent.atomic.AtomicReference

/**
 * Project-wide state of the Spotless formatter: the last reported problem (shown by the status bar widget) and the
 * notifications that have already been shown (so an unchanged problem does not produce a balloon on every save).
 */
@Service(Service.Level.PROJECT)
class SpotlessStatus(private val project: Project) {

    /** A problem reported by the formatter. [type] is [NotificationType.ERROR] or [NotificationType.WARNING]. */
    data class Problem(val title: String, val content: String, val type: NotificationType)

    fun interface Listener {
        fun statusChanged()
    }

    private val deduplicator = NotificationDeduplicator()
    private val lastProblem = AtomicReference<Problem?>(null)

    val problem: Problem?
        get() = lastProblem.get()

    /**
     * Records [problem] as the current status and returns whether a notification should be shown for it, i.e. it has
     * not been shown since the last successful run, the last settings change or within the cooldown.
     */
    fun reportProblem(problem: Problem): Boolean {
        val previous = lastProblem.getAndSet(problem)
        if (previous != problem) fireChanged()
        return deduplicator.shouldShow("${problem.type}|${problem.title}|${problem.content}", settingsFingerprint())
    }

    /** A file was formatted successfully: clears the problem and shows the next problem again. */
    fun reportSuccess() {
        deduplicator.reset()
        if (lastProblem.getAndSet(null) != null) fireChanged()
    }

    /** The settings were changed: problems are shown again, since they may have been fixed or changed. */
    fun settingsChanged() {
        deduplicator.reset()
        fireChanged()
    }

    private fun fireChanged() {
        if (!project.isDisposed) project.messageBus.syncPublisher(TOPIC).statusChanged()
    }

    /** Detects settings changes that were not made through the settings dialog. */
    private fun settingsFingerprint(): String? =
        try {
            JDOMUtil.write(XmlSerializer.serialize(SpotlessFormatSettings.getInstance(project).state, null))
        } catch (e: Exception) {
            LOG.debug("Could not compute the settings fingerprint", e)
            null
        }

    companion object {
        @Topic.ProjectLevel
        val TOPIC: Topic<Listener> = Topic(Listener::class.java, Topic.BroadcastDirection.NONE)

        private val LOG = logger<SpotlessStatus>()

        fun getInstance(project: Project): SpotlessStatus = project.getService(SpotlessStatus::class.java)
    }
}
