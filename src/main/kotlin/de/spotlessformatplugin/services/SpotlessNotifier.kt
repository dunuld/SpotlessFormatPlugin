package de.spotlessformatplugin.services

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import de.spotlessformatplugin.SpotlessBundle
import de.spotlessformatplugin.settings.SpotlessFormatSettings

/**
 * Shows Spotless notifications for a project. Problems are recorded in the project-level [SpotlessStatus] (shown by the
 * status bar widget) and an identical problem is shown only once until a file was formatted successfully, the settings
 * changed or a cooldown passed - otherwise a broken configuration would produce a balloon on every save. All instances
 * for the same project share that state.
 */
class SpotlessNotifier(private val project: Project) {

    /** A problem with the plugin settings (missing or unreadable files etc.). */
    fun notifyConfigurationError(content: String) =
        notifyProblem(SpotlessBundle.message("notification.title.configuration.error"), content, NotificationType.ERROR)

    /** Formatting itself failed (syntax error, formatter crashed, external tool failed). */
    fun notifyError(content: String) =
        notifyProblem(SpotlessBundle.message("notification.title.formatting.failed"), content, NotificationType.ERROR)

    fun notifyWarning(content: String) =
        notifyProblem(SpotlessBundle.message("notification.title.warning"), content, NotificationType.WARNING)

    /** Shown only when success notifications are enabled (off by default to avoid a balloon on every save). */
    fun notifySuccess(content: String) {
        LOG.debug(content)
        // Quiet runs (e.g. the commit check) only compare results: they must not change the status or the deduplication.
        if (QUIET.get()) return
        status().reportSuccess()
        if (!settings().showSuccessNotifications) return
        notify(SpotlessBundle.message("notification.title.success"), content, NotificationType.INFORMATION)
    }

    private fun notifyProblem(title: String, content: String, type: NotificationType) {
        if (QUIET.get()) {
            LOG.info("$title: $content")
            return
        }
        val shouldShow = status().reportProblem(SpotlessStatus.Problem(title, content, type))
        if (!shouldShow) {
            LOG.debug("$title (already shown): $content")
            return
        }
        LOG.info("$title: $content")
        if (!settings().enableNotifications) return
        notify(title, content, type)
    }

    private fun notify(title: String, content: String, type: NotificationType) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup(GROUP_ID)
            .createNotification(title, content, type)
            .notify(project)
    }

    private fun status(): SpotlessStatus = SpotlessStatus.getInstance(project)

    private fun settings(): SpotlessFormatSettings.State =
        SpotlessFormatSettings.getInstance(project).state

    companion object {
        const val GROUP_ID = "Spotless Formatter"
        private val LOG = logger<SpotlessNotifier>()
        private val QUIET: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }

        /**
         * Runs [action] without showing notifications on the current thread; messages are still logged. Used by
         * checks that run the formatters only to compare the result (e.g. the commit check).
         */
        fun <T> quietly(action: () -> T): T {
            val previous = QUIET.get()
            QUIET.set(true)
            try {
                return action()
            } finally {
                QUIET.set(previous)
            }
        }
    }
}
