package de.spotlessformatplugin.services

import com.intellij.notification.Notification
import com.intellij.notification.NotificationType
import com.intellij.notification.Notifications
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.spotlessformatplugin.settings.SpotlessFormatSettings

class SpotlessNotifierTest : BasePlatformTestCase() {

    private val received = mutableListOf<Notification>()

    override fun setUp() {
        super.setUp()
        SpotlessFormatSettings.getInstance(project).loadState(SpotlessFormatSettings.State())
        // The light test project is shared between tests: forget the problems reported by earlier tests.
        SpotlessStatus.getInstance(project).reportSuccess()
        project.messageBus.connect(testRootDisposable).subscribe(Notifications.TOPIC, object : Notifications {
            override fun notify(notification: Notification) {
                if (notification.groupId == SpotlessNotifier.GROUP_ID) received.add(notification)
            }
        })
    }

    fun testSuccessNotificationsAreOffByDefault() {
        SpotlessNotifier(project).notifySuccess("formatted")
        assertEmpty(received)

        SpotlessFormatSettings.getInstance(project).state.showSuccessNotifications = true
        SpotlessNotifier(project).notifySuccess("formatted")
        assertEquals(1, received.size)
    }

    fun testErrorsUseSpecificTitlesAndCanBeDisabled() {
        val notifier = SpotlessNotifier(project)
        notifier.notifyError("boom")
        notifier.notifyConfigurationError("missing file")
        assertEquals(listOf("Spotless formatting failed", "Spotless configuration error"), received.map { it.title })

        SpotlessFormatSettings.getInstance(project).state.enableNotifications = false
        notifier.notifyError("boom")
        notifier.notifyWarning("careful")
        assertEquals(2, received.size)
    }

    fun testIdenticalProblemIsShownOnlyOnceUntilSuccess() {
        val notifier = SpotlessNotifier(project)
        repeat(3) { notifier.notifyConfigurationError("missing file") }
        assertEquals(1, received.size)

        // Instances share the project-level state.
        SpotlessNotifier(project).notifyConfigurationError("missing file")
        assertEquals(1, received.size)

        notifier.notifyConfigurationError("other file")
        assertEquals(2, received.size)

        notifier.notifySuccess("formatted")
        notifier.notifyConfigurationError("missing file")
        assertEquals(3, received.size)
    }

    fun testQuietRunsDoNotAffectStatusOrDeduplication() {
        val notifier = SpotlessNotifier(project)
        SpotlessNotifier.quietly { notifier.notifyConfigurationError("missing file") }
        assertEmpty(received)
        assertNull(SpotlessStatus.getInstance(project).problem)

        // The problem was never shown, so it must not be suppressed afterwards.
        notifier.notifyConfigurationError("missing file")
        assertEquals(1, received.size)

        // A quiet success (e.g. the commit check) must not reset the deduplication either.
        SpotlessNotifier.quietly { notifier.notifySuccess("formatted") }
        notifier.notifyConfigurationError("missing file")
        assertEquals(1, received.size)
    }

    fun testProblemsAreShownAgainAfterSettingsChange() {
        val notifier = SpotlessNotifier(project)
        notifier.notifyError("boom")
        notifier.notifyError("boom")
        assertEquals(1, received.size)

        SpotlessStatus.getInstance(project).settingsChanged()
        notifier.notifyError("boom")
        assertEquals(2, received.size)

        // Settings changed without the settings dialog are detected as well.
        SpotlessFormatSettings.getInstance(project).state.formatterXmlPath = "changed.xml"
        notifier.notifyError("boom")
        assertEquals(3, received.size)
    }

    fun testStatusTracksLastProblemEvenWithoutNotifications() {
        val status = SpotlessStatus.getInstance(project)
        SpotlessFormatSettings.getInstance(project).state.enableNotifications = false
        val notifier = SpotlessNotifier(project)

        notifier.notifyWarning("careful")
        assertEquals(SpotlessStatus.Problem("Spotless formatter", "careful", NotificationType.WARNING), status.problem)
        notifier.notifyConfigurationError("missing file")
        assertEquals(NotificationType.ERROR, status.problem?.type)
        assertEmpty(received)

        notifier.notifySuccess("formatted")
        assertNull(status.problem)
    }
}
