package de.spotlessformatplugin.checkin

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import kotlinx.coroutines.runBlocking

class SpotlessCheckinHandlerTest : BasePlatformTestCase() {

    override fun setUp() {
        super.setUp()
        SpotlessFormatSettings.getInstance(project).loadState(SpotlessFormatSettings.State())
        SpotlessFormatSettings.getInstance(project).state.useSpotlessConfig = true
    }

    fun testCheckIsDisabledByDefaultAndFollowsTheSetting() {
        val handler = SpotlessCheckinHandler(project)
        assertFalse(handler.isEnabled())

        SpotlessFormatSettings.getInstance(project).state.checkFormattingBeforeCommit = true
        assertTrue(handler.isEnabled())
    }

    fun testNoProblemWhenAllFilesAreFormatted() {
        val file = myFixture.addFileToProject("Test.java", "class Test {\n}\n").virtualFile
        assertNull(check(listOf(file)))
    }

    fun testProblemListsUnformattedFilesAndFormatsThemOnRequest() {
        val formatted = myFixture.addFileToProject("Formatted.java", "class Formatted {\n}\n").virtualFile
        val unformatted = myFixture.addFileToProject("Unformatted.java", "class Unformatted {   \n}").virtualFile

        val problem = check(listOf(formatted, unformatted))

        assertNotNull(problem)
        assertEquals(listOf(unformatted), problem!!.files)
        assertEquals("1 file is not formatted according to the Spotless settings: Unformatted.java", problem.text)

        problem.showDetails(project)
        assertEquals("class Unformatted {\n}\n", myFixture.getDocument(myFixture.psiManager.findFile(unformatted)!!).text)
    }

    fun testProblemTextShortensLongFileLists() {
        val files = (1..7).map { myFixture.addFileToProject("T$it.java", "class T$it {   \n}").virtualFile }

        val problem = check(files)

        assertEquals(
            "7 files are not formatted according to the Spotless settings: T1.java, T2.java, T3.java, T4.java, T5.java and 2 more",
            problem!!.text
        )
    }

    private fun check(files: List<VirtualFile>): SpotlessFormatCommitProblem? {
        val handler = SpotlessCheckinHandler(project)
        val future = ApplicationManager.getApplication().executeOnPooledThread<SpotlessFormatCommitProblem?> {
            runBlocking { handler.check(files) }
        }
        return PlatformTestUtil.waitForFuture(future, 60_000)
    }
}
