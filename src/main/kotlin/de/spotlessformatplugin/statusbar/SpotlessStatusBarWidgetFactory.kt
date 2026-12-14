package de.spotlessformatplugin.statusbar

import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory
import com.intellij.openapi.wm.impl.status.widget.StatusBarWidgetsManager
import de.spotlessformatplugin.SpotlessBundle
import de.spotlessformatplugin.settings.SpotlessFormatSettings

/** Shows the Spotless status of the project in the status bar while Spotless is used (on save or for Reformat Code). */
class SpotlessStatusBarWidgetFactory : StatusBarWidgetFactory {

    override fun getId(): String = SpotlessStatusBarWidget.ID

    override fun getDisplayName(): String = SpotlessBundle.message("statusbar.widget.name")

    override fun isAvailable(project: Project): Boolean {
        val state = SpotlessFormatSettings.getInstance(project).state
        return state.executeOnSave || state.overrideReformatAction
    }

    override fun createWidget(project: Project): StatusBarWidget = SpotlessStatusBarWidget(project)

    companion object {
        /** Re-evaluates [isAvailable], e.g. after the settings changed. */
        fun update(project: Project) {
            if (project.isDisposed) return
            project.getService(StatusBarWidgetsManager::class.java)?.updateWidget(SpotlessStatusBarWidgetFactory::class.java)
        }
    }
}
