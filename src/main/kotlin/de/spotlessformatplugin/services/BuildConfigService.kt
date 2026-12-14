package de.spotlessformatplugin.services

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import de.spotlessformatplugin.SpotlessBundle
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Applies the Spotless configuration of the build (see [BuildConfigDetector]) to the plugin settings when
 * "Use configuration from build file" is enabled. If nothing supported is detected, the IDE settings are used and a
 * warning is shown once per build file and reason.
 */
@Service(Service.Level.PROJECT)
class BuildConfigService(private val project: Project) {

    private val notifier = SpotlessNotifier(project)
    private val warned = ConcurrentHashMap.newKeySet<String>()

    /**
     * @param state a copy of the project settings
     * @param boundary directory above which no build files are searched (normally the project root)
     * @return the settings to format [file] with
     */
    fun effectiveSettings(
        state: SpotlessFormatSettings.State,
        file: VirtualFile,
        boundary: VirtualFile?
    ): SpotlessFormatSettings.State {
        if (!state.useBuildConfiguration) return state
        val startDir = file.parent?.takeIf { it.isInLocalFileSystem }?.path?.let(::File) ?: return state
        val boundaryDir = boundary?.takeIf { it.isInLocalFileSystem }?.path?.let(::File) ?: project.basePath?.let(::File)

        return when (val detection = BuildConfigDetector.detect(startDir, boundaryDir)) {
            is BuildConfigDetection.Detected -> detection.config.applyTo(state)
            is BuildConfigDetection.Unsupported -> {
                warnOnce(
                    "${detection.buildFile.path}|${detection.reason}",
                    SpotlessBundle.message("notification.build.config.unsupported", detection.buildFile.path, detection.reason)
                )
                state
            }
            BuildConfigDetection.NotFound -> {
                warnOnce("not-found|${boundaryDir?.path}", SpotlessBundle.message("notification.build.config.not.found"))
                state
            }
        }
    }

    private fun warnOnce(key: String, message: String) {
        if (warned.add(key)) notifier.notifyWarning(message)
    }

    companion object {
        fun getInstance(project: Project): BuildConfigService = project.getService(BuildConfigService::class.java)
    }
}
