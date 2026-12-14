package de.spotlessformatplugin.services

import com.intellij.codeInsight.actions.VcsFacade
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.util.TextRange
import com.intellij.testFramework.LightVirtualFile
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.runBlocking
import de.spotlessformatplugin.services.formatters.LineRange
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import java.io.File

class SpotlessRunnerTest : BasePlatformTestCase() {

    private lateinit var spotlessRunner: SpotlessRunner
    private lateinit var tempDir: File

    override fun setUp() {
        super.setUp()
        tempDir = java.nio.file.Files.createTempDirectory("spotlessTest").toFile()
        spotlessRunner = project.getService(SpotlessRunner::class.java)
        val settings = SpotlessFormatSettings.getInstance(project)
        settings.loadState(SpotlessFormatSettings.State())
    }

    override fun tearDown() {
        try {
            tempDir.deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    fun testFormatFileWithEclipseIntegration() {
        val formatterFile = File(tempDir, "formatter.xml")
        formatterFile.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <profiles version="13">
                <profile kind="CodeFormatterProfile" name="Test" version="13">
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.char" value="space"/>
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.size" value="4"/>
                    <setting id="org.eclipse.jdt.core.formatter.indentation.size" value="4"/>
                </profile>
            </profiles>
            """.trimIndent()
        )
        val importOrderFile = File(tempDir, "import.order")
        importOrderFile.createNewFile()

        val settings = SpotlessFormatSettings.getInstance(project)
        settings.state.formatterXmlPath = formatterFile.absolutePath
        settings.state.importOrderPath = importOrderFile.absolutePath

        val before = """
            public class Test {
            public void test() {
            int i = 0;
            }
            }
        """.trimIndent()

        val psiFile = myFixture.configureByText("Test.java", before)
        spotlessRunner.formatFile(psiFile.virtualFile)

        val expected = "public class Test {\n    public void test() {\n        int i = 0;\n    }\n}\n"
        assertEquals(expected, psiFile.text)
    }

    fun testFormatFileWithGoogleJavaFormatIntegration() {
        val settings = SpotlessFormatSettings.getInstance(project)
        settings.state.formatterType = SpotlessFormatSettings.FormatterType.GOOGLE_JAVA_FORMAT

        val before = "public class Test { public void test() {} }"
        val psiFile = myFixture.configureByText("Test.java", before)

        spotlessRunner.formatFile(psiFile.virtualFile)

        val expected = "public class Test {\n  public void test() {}\n}\n"
        assertEquals(expected, psiFile.text)
    }

    fun testFormatFileWithPalantirJavaFormatIntegration() {
        val settings = SpotlessFormatSettings.getInstance(project)
        settings.state.formatterType = SpotlessFormatSettings.FormatterType.PALANTIR_JAVA_FORMAT

        val before = "public class Test { public void test() {} }"
        val psiFile = myFixture.configureByText("Test.java", before)

        spotlessRunner.formatFile(psiFile.virtualFile)

        val expected = "public class Test {\n    public void test() {}\n}\n"
        assertEquals(expected, psiFile.text)
    }

    fun testLicenseHeaderIsAppliedAfterFormatter() {
        val headerFile = File(tempDir, "HEADER").apply { writeText("/* License */\n") }
        val settings = SpotlessFormatSettings.getInstance(project)
        settings.state.formatterType = SpotlessFormatSettings.FormatterType.GOOGLE_JAVA_FORMAT
        settings.state.licenseHeaderPath = headerFile.absolutePath

        val before = "// old\npackage a;\npublic class Test { public void test() {} }"
        val psiFile = myFixture.configureByText("Test.java", before)

        spotlessRunner.formatFile(psiFile.virtualFile)

        val expected = "/* License */\npackage a;\n\npublic class Test {\n  public void test() {}\n}\n"
        assertEquals(expected, psiFile.text)
    }

    fun testLicenseHeaderIsAppliedInGenericMode() {
        val headerFile = File(tempDir, "HEADER").apply { writeText("/* License */\n") }
        val settings = SpotlessFormatSettings.getInstance(project)
        settings.state.useSpotlessConfig = true
        settings.state.licenseHeaderPath = headerFile.absolutePath

        val psiFile = myFixture.configureByText("Test.java", "package a;   \nclass Test {}")
        spotlessRunner.formatFile(psiFile.virtualFile)

        assertEquals("/* License */\npackage a;\nclass Test {}\n", psiFile.text)
    }

    fun testMissingLicenseHeaderFileAbortsFormatting() {
        val settings = SpotlessFormatSettings.getInstance(project)
        settings.state.useSpotlessConfig = true
        settings.state.licenseHeaderPath = File(tempDir, "missing-header.txt").absolutePath

        val before = "class Test {}   "
        val psiFile = myFixture.configureByText("Test.java", before)
        spotlessRunner.formatFile(psiFile.virtualFile)

        assertEquals(before, psiFile.text)
    }

    fun testFormatFileWithSpotlessConfigIntegration() {
        val settings = SpotlessFormatSettings.getInstance(project)
        settings.state.useSpotlessConfig = true

        val before = "public class Test {   \n    int a = 1;   \n}"
        val psiFile = myFixture.configureByText("Test.java", before)
        spotlessRunner.formatFile(psiFile.virtualFile)

        val expected = "public class Test {\n    int a = 1;\n}\n"
        assertEquals(expected, psiFile.text)
    }

    fun testFormatFileValidationFailureAbortsFormatting() {
        val settings = SpotlessFormatSettings.getInstance(project)
        settings.state.formatterXmlPath = "/non/existent/path.xml"

        val before = "public class Test {}"
        val psiFile = myFixture.configureByText("Test.java", before)
        spotlessRunner.formatFile(psiFile.virtualFile)

        assertEquals(before, psiFile.text)
    }

    private fun configureEclipse() {
        val formatterFile = File(tempDir, "formatter.xml")
        formatterFile.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <profiles version="13">
                <profile kind="CodeFormatterProfile" name="Test" version="13">
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.char" value="space"/>
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.size" value="4"/>
                    <setting id="org.eclipse.jdt.core.formatter.indentation.size" value="4"/>
                </profile>
            </profiles>
            """.trimIndent()
        )
        val importOrderFile = File(tempDir, "import.order").apply { createNewFile() }
        val state = SpotlessFormatSettings.getInstance(project).state
        state.formatterXmlPath = formatterFile.absolutePath
        state.importOrderPath = importOrderFile.absolutePath
    }

    fun testResultIsDiscardedWhenDocumentChangedDuringFormatting() {
        configureEclipse()
        val psiFile = myFixture.configureByText("Test.java", "public class Test {\nint a;\n}")
        val document = myFixture.editor.document

        val snapshot = spotlessRunner.createSnapshot(psiFile.virtualFile)!!
        val formatted = spotlessRunner.computeFormattedText(snapshot)!!

        // The user types while the formatter is running.
        WriteCommandAction.runWriteCommandAction(project) {
            document.insertString(document.textLength, "// typed while formatting")
        }

        val applied = WriteCommandAction.writeCommandAction(project)
            .compute<Boolean, RuntimeException> { spotlessRunner.applyIfUnchanged(snapshot, formatted) }

        assertFalse(applied)
        assertEquals("public class Test {\nint a;\n}// typed while formatting", document.text)
    }

    fun testFormatInBackgroundAppliesResult() {
        configureEclipse()
        val psiFile = myFixture.configureByText("Test.java", "public class Test {\nint a;\n}")

        val future = ApplicationManager.getApplication().executeOnPooledThread<Boolean> {
            runBlocking { spotlessRunner.formatInBackground(psiFile.virtualFile) }
        }
        assertTrue(PlatformTestUtil.waitForFuture(future, 60_000))

        assertEquals("public class Test {\n    int a;\n}\n", myFixture.editor.document.text)
    }

    fun testChangedLinesFromSnapshotLimitFormatting() {
        configureEclipse()
        val psiFile = myFixture.configureByText("Test.java", "public class Test {\n    int a;\nint  b;   \n    int  c;   \n}")

        val snapshot = spotlessRunner.createSnapshot(psiFile.virtualFile)!!
        val limited = SpotlessRunner.Snapshot(
            file = snapshot.file,
            document = snapshot.document,
            text = snapshot.text,
            modificationStamp = snapshot.modificationStamp,
            settings = snapshot.settings,
            configPath = snapshot.configPath,
            javaRelease = snapshot.javaRelease,
            changedLines = listOf(LineRange(2, 3))
        )

        assertEquals("public class Test {\n    int a;\n    int b;\n    int  c;   \n}", spotlessRunner.computeFormattedText(limited))
    }

    fun testOnlyChangedLinesFormatsWholeFileWhenNotUnderVcs() {
        val psiFile = myFixture.configureByText("Test.java", "class Test {}   ")

        val snapshot = ApplicationManager.getApplication().runReadAction<SpotlessRunner.Snapshot?> {
            spotlessRunner.createSnapshot(psiFile.virtualFile, onlyChangedLines = true)
        }!!

        assertNull(snapshot.changedLines)
    }

    fun testOnlyChangedLinesUsesVcsBaseRevision() {
        val psiFile = myFixture.configureByText("Test.java", "class Test {\n  int a;\n  int b;\n}\n")
        psiFile.putUserData(VcsFacade.TEST_REVISION_CONTENT, "class Test {\n  int a;\n}\n")

        val changedLines = ApplicationManager.getApplication().runReadAction<List<LineRange>?> {
            VcsChangedLines.compute(project, psiFile.virtualFile, myFixture.editor.document)
        }

        // Only the platform's VCS implementation evaluates the test revision; without it the whole file is formatted.
        if (VcsFacade.getInstance().javaClass == VcsFacade::class.java) {
            assertNull(changedLines)
        } else {
            assertEquals(listOf(LineRange(2, 3)), changedLines)
        }
    }

    fun testTextRangesAreConvertedToLineRanges() {
        val document = myFixture.configureByText("Test.java", "a\nbb\nccc\nd").let { myFixture.editor.document }
        val ranges = VcsChangedLines.toLineRanges(document, listOf(TextRange(2, 4), TextRange(5, 11), TextRange(0, 0)))
        assertEquals(listOf(LineRange(1, 2), LineRange(2, 4), LineRange(0, 1)), ranges)
    }

    fun testOnlySupportedProjectFilesAreEligibleForSave() {
        val javaFile = myFixture.configureByText("Test.java", "class Test {}").virtualFile
        val textFile = myFixture.configureByText("notes.txt", "text").virtualFile
        val externalFile = LightVirtualFile("External.java", "class External {}")

        ApplicationManager.getApplication().runReadAction {
            assertTrue(spotlessRunner.isEligibleForSave(javaFile))
            assertFalse(spotlessRunner.isEligibleForSave(textFile))
            assertFalse(spotlessRunner.isEligibleForSave(externalFile))
        }
    }
}
