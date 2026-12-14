package de.spotlessformatplugin.actions

import com.intellij.openapi.ui.DialogWrapper
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import javax.swing.DefaultButtonModel

class ExportBuildConfigDialogTest : BasePlatformTestCase() {

    /** Building the panel used to throw "Button group must be defined before using radio button". */
    fun testDialogPanelIsBuilt() {
        val dialog = ExportBuildConfigDialog(project, SpotlessFormatSettings.State(), enableBuildConfiguration = {})
        try {
            val (insert, clipboard) = dialog.modeRadioButtons
            val group = (insert.model as DefaultButtonModel).group
            assertNotNull("radio buttons must be in a button group", group)
            assertSame(group, (clipboard.model as DefaultButtonModel).group)
            assertTrue("exactly one mode must be selected", insert.isSelected != clipboard.isSelected)
        } finally {
            dialog.close(DialogWrapper.CANCEL_EXIT_CODE)
        }
    }
}
