package de.spotlessformatplugin.services

import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import kotlinx.coroutines.runBlocking

class SpotlessFormatCheckTest : BasePlatformTestCase() {

    private val received = mutableListOf<Notification>()

    override fun setUp() {
        super.setUp()
        SpotlessFormatSettings.getInstance(project).loadState(SpotlessFormatSettings.State())
        project.messageBus.connect(testRootDisposable).subscribe(Notifications.TOPIC, object : Notifications {
            override fun notify(notification: Notification) {
                if (notification.groupId == SpotlessNotifier.GROUP_ID) received.add(notification)
            }
        })
    }

    fun testIsFormattedComparesTextIgnoringLineSeparators() {
        assertTrue(SpotlessFormatCheck.isFormatted("a\nb\n", "a\nb\n"))
        assertTrue(SpotlessFormatCheck.isFormatted("a\nb\n", "a\r\nb\r\n"))
        assertFalse(SpotlessFormatCheck.isFormatted("a  \nb", "a\nb\n"))
    }

    fun testReportsOnlyUnformattedSupportedFilesWithoutModifyingThem() {
        SpotlessFormatSettings.getInstance(project).state.useSpotlessConfig = true
        val formatted = myFixture.addFileToProject("Formatted.java", "class Formatted {\n}\n").virtualFile
        val unformattedText = "class Unformatted {   \n}"
        val unformatted = myFixture.addFileToProject("Unformatted.java", unformattedText).virtualFile
        val unsupported = myFixture.addFileToProject("notes.txt", "text   ").virtualFile

        val result = check(listOf(formatted, unformatted, unsupported))

        assertEquals(listOf(unformatted), result.unformatted)
        assertEmpty(result.failed)
        assertEquals(unformattedText, myFixture.getDocument(myFixture.psiManager.findFile(unformatted)!!).text)
    }

    fun testFormatterFailuresAreReportedWithoutNotifications() {
        SpotlessFormatSettings.getInstance(project).state.formatterXmlPath = "/non/existent/path.xml"
        val file = myFixture.addFileToProject("Test.java", "class Test {}").virtualFile

        val result = check(listOf(file))

        assertEmpty(result.unformatted)
        assertEquals(listOf(file), result.failed)
        assertEmpty(received)
    }

    fun testQuietlySuppressesNotificationsOnlyInsideTheBlock() {
        val notifier = SpotlessNotifier(project)
        SpotlessNotifier.quietly { notifier.notifyError("hidden") }
        assertEmpty(received)

        notifier.notifyError("shown")
        assertEquals(1, received.size)
    }

    private fun check(files: List<VirtualFile>): SpotlessFormatCheck.Result {
        val future = ApplicationManager.getApplication().executeOnPooledThread<SpotlessFormatCheck.Result> {
            runBlocking { SpotlessFormatCheck.check(project, files) }
        }
        return PlatformTestUtil.waitForFuture(future, 60_000)
    }
}
