package de.spotlessformatplugin.actions

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import de.spotlessformatplugin.settings.SpotlessFormatSettings

/** Tools | Export Spotless Configuration to Build File: see [ExportBuildConfigDialog]. */
class ExportBuildConfigAction : DumbAwareAction() {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        event.presentation.isEnabledAndVisible = event.project?.basePath != null
    }

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val settings = SpotlessFormatSettings.getInstance(project)
        ExportBuildConfigDialog(
            project,
            settings.state.copy(),
            enableBuildConfiguration = { settings.state.useBuildConfiguration = true }
        ).show()
    }
}
