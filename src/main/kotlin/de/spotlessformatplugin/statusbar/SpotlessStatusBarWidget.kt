package de.spotlessformatplugin.statusbar

import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.util.Consumer
import de.spotlessformatplugin.SpotlessBundle
import de.spotlessformatplugin.services.SpotlessStatus
import de.spotlessformatplugin.settings.SpotlessFormatConfigurable
import java.awt.Component
import java.awt.event.MouseEvent

/** "Spotless: OK / warning / error" with the last problem as tooltip. A click opens the plugin settings. */
class SpotlessStatusBarWidget(private val project: Project) : StatusBarWidget, StatusBarWidget.TextPresentation {

    @Volatile
    private var statusBar: StatusBar? = null

    override fun ID(): String = ID

    override fun getPresentation(): StatusBarWidget.WidgetPresentation = this

    override fun install(statusBar: StatusBar) {
        this.statusBar = statusBar
        project.messageBus.connect(this).subscribe(SpotlessStatus.TOPIC, SpotlessStatus.Listener {
            ApplicationManager.getApplication().invokeLater(
                { this.statusBar?.updateWidget(ID) },
                { project.isDisposed }
            )
        })
    }

    override fun dispose() {
        statusBar = null
    }

    override fun getText(): String = text(SpotlessStatus.getInstance(project).problem)

    override fun getAlignment(): Float = Component.CENTER_ALIGNMENT

    override fun getTooltipText(): String = tooltip(SpotlessStatus.getInstance(project).problem)

    override fun getClickConsumer(): Consumer<MouseEvent> = Consumer {
        if (!project.isDisposed) {
            ShowSettingsUtil.getInstance().showSettingsDialog(project, SpotlessFormatConfigurable::class.java)
        }
    }

    companion object {
        const val ID = "de.spotlessformatplugin.SpotlessStatus"

        internal fun text(problem: SpotlessStatus.Problem?): String = when {
            problem == null -> SpotlessBundle.message("statusbar.text.ok")
            problem.type == NotificationType.ERROR -> SpotlessBundle.message("statusbar.text.error")
            else -> SpotlessBundle.message("statusbar.text.warning")
        }

        internal fun tooltip(problem: SpotlessStatus.Problem?): String =
            if (problem == null) {
                SpotlessBundle.message("statusbar.tooltip.ok")
            } else {
                // Notification contents may contain HTML (e.g. <br>), so the tooltip is rendered as HTML as well.
                "<html><b>${StringUtil.escapeXmlEntities(problem.title)}</b><br>${problem.content}<br><br>" +
                    "${SpotlessBundle.message("statusbar.tooltip.click")}</html>"
            }
    }
}
