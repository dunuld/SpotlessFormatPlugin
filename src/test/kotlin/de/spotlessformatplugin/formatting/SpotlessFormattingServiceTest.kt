package de.spotlessformatplugin.formatting

import com.intellij.formatting.service.FormattingService
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.codeStyle.CodeStyleManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.spotlessformatplugin.settings.SpotlessFormatSettings

class SpotlessFormattingServiceTest : BasePlatformTestCase() {

    private val service: SpotlessFormattingService
        get() = FormattingService.EP_NAME.findExtensionOrFail(SpotlessFormattingService::class.java)

    override fun setUp() {
        super.setUp()
        val settings = SpotlessFormatSettings.getInstance(project)
        settings.loadState(SpotlessFormatSettings.State())
        settings.state.useSpotlessConfig = true // generic steps, no external configuration needed
    }

    private fun enableOverride() {
        SpotlessFormatSettings.getInstance(project).state.overrideReformatAction = true
    }

    fun testDeclaresNoOptionalFeatures() {
        assertEmpty(service.features)
    }

    fun testCanFormatOnlyWhenOptionIsEnabledAndExtensionIsSupported() {
        val javaFile = myFixture.addFileToProject("Test.java", "class Test {}")
        val textFile = myFixture.addFileToProject("notes.txt", "text")

        assertFalse(service.canFormat(javaFile))

        enableOverride()
        assertTrue(service.canFormat(javaFile))
        assertFalse(service.canFormat(textFile))

        SpotlessFormatSettings.getInstance(project).state.supportedExtensions = "txt"
        assertFalse(service.canFormat(javaFile))
        assertTrue(service.canFormat(textFile))
    }

    fun testReformatWholeFileUsesSpotless() {
        enableOverride()
        val file = myFixture.configureByText("Test.java", "class Test {}   ")

        WriteCommandAction.runWriteCommandAction(project) {
            CodeStyleManager.getInstance(project).reformat(file)
        }

        assertEquals("class Test {}\n", myFixture.editor.document.text)
    }

    fun testReformatCodeActionUsesSpotless() {
        enableOverride()
        myFixture.configureByText("Test.java", "class Test {}   ")

        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_REFORMAT)

        assertEquals("class Test {}\n", myFixture.editor.document.text)
    }

    fun testReformatUsesIdeFormatterWhenOptionIsOff() {
        val file = myFixture.configureByText("Test.java", "class Test {}   ")

        WriteCommandAction.runWriteCommandAction(project) {
            CodeStyleManager.getInstance(project).reformat(file)
        }

        assertFalse(myFixture.editor.document.text.endsWith("\n"))
    }

    fun testRangeFormattingIsLeftToTheIdeFormatter() {
        enableOverride()
        val file = myFixture.configureByText("Test.java", "class Test {}   ")

        WriteCommandAction.runWriteCommandAction(project) {
            CodeStyleManager.getInstance(project).reformatRange(file, 0, 5)
        }

        assertFalse(myFixture.editor.document.text.endsWith("\n"))
    }
}
