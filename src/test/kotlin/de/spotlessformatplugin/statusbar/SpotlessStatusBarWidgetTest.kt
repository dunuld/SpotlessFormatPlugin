package de.spotlessformatplugin.statusbar

import com.intellij.notification.NotificationType
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.spotlessformatplugin.services.SpotlessNotifier
import de.spotlessformatplugin.services.SpotlessStatus
import de.spotlessformatplugin.settings.SpotlessFormatSettings

class SpotlessStatusBarWidgetTest : BasePlatformTestCase() {

    override fun setUp() {
        super.setUp()
        SpotlessFormatSettings.getInstance(project).loadState(SpotlessFormatSettings.State())
        SpotlessStatus.getInstance(project).reportSuccess()
    }

    fun testAvailableOnlyWhenSpotlessIsUsed() {
        val factory = SpotlessStatusBarWidgetFactory()
        val state = SpotlessFormatSettings.getInstance(project).state
        assertFalse(factory.isAvailable(project))

        state.executeOnSave = true
        assertTrue(factory.isAvailable(project))

        state.executeOnSave = false
        state.overrideReformatAction = true
        assertTrue(factory.isAvailable(project))
    }

    fun testShowsLastProblem() {
        val widget = SpotlessStatusBarWidgetFactory().createWidget(project) as SpotlessStatusBarWidget
        Disposer.register(testRootDisposable, widget)
        assertEquals("Spotless: OK", widget.getText())

        SpotlessNotifier(project).notifyConfigurationError("Eclipse Formatter XML not found")
        assertEquals("Spotless: error", widget.getText())
        assertTrue(widget.getTooltipText().contains("Eclipse Formatter XML not found"))
        assertTrue(widget.getTooltipText().contains("Spotless configuration error"))

        SpotlessNotifier(project).notifySuccess("formatted")
        assertEquals("Spotless: OK", widget.getText())
    }

    fun testWarningText() {
        val problem = SpotlessStatus.Problem("Spotless formatter", "a < b", NotificationType.WARNING)
        assertEquals("Spotless: warning", SpotlessStatusBarWidget.text(problem))
    }
}
