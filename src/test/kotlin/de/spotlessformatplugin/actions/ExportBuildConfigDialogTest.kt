package de.spotlessformatplugin.actions

import com.intellij.openapi.ui.DialogWrapper
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.ui.UIUtil
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import javax.swing.DefaultButtonModel
import javax.swing.JRadioButton

class ExportBuildConfigDialogTest : BasePlatformTestCase() {

    /** Building the panel used to throw "Button group must be defined before using radio button". */
    fun testDialogPanelIsBuilt() {
        val dialog = ExportBuildConfigDialog(project, SpotlessFormatSettings.State(), enableBuildConfiguration = {})
        try {
            val radioButtons = UIUtil.findComponentsOfType(dialog.contentPanel, JRadioButton::class.java)
            assertEquals(2, radioButtons.size)
            val group = (radioButtons[0].model as DefaultButtonModel).group
            assertNotNull(group)
            assertSame(group, (radioButtons[1].model as DefaultButtonModel).group)
            assertEquals(1, radioButtons.count { it.isSelected })
        } finally {
            dialog.close(DialogWrapper.CANCEL_EXIT_CODE)
        }
    }
}
