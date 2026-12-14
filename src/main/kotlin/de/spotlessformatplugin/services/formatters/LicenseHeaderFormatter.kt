package de.spotlessformatplugin.services.formatters

import com.diffplug.spotless.Formatter as SpotlessFormatter
import com.diffplug.spotless.LineEnding
import com.diffplug.spotless.generic.LicenseHeaderStep
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import de.spotlessformatplugin.SpotlessBundle
import de.spotlessformatplugin.services.SpotlessNotifier
import de.spotlessformatplugin.services.SpotlessPaths
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import java.io.File

/**
 * Applies the optional license header file to Java files with Spotless' [LicenseHeaderStep] (like `licenseHeaderFile`
 * in a Spotless build configuration). Everything before the first `package`/`import`/type declaration is replaced by
 * the header. Years in an existing header are preserved; `$YEAR` in the header file is replaced by the current year.
 */
class LicenseHeaderFormatter(
    private val project: Project,
    private val notifier: SpotlessNotifier
) {

    /**
     * @return the text with the license header applied, the unchanged text if no license header is configured or the
     * file is not a Java file, or `null` if applying the header failed (the user has been notified).
     */
    fun format(virtualFile: VirtualFile, text: String, settings: SpotlessFormatSettings.State): String? {
        if (!virtualFile.extension.equals("java", ignoreCase = true)) return text
        val headerFile = SpotlessPaths.resolve(project, settings.licenseHeaderPath) ?: return text

        return try {
            apply(text, headerFile.readText(Charsets.UTF_8), File(virtualFile.path))
        } catch (e: Exception) {
            notifier.notifyError(
                SpotlessBundle.message("notification.license.header.failed", virtualFile.name, e.message ?: e.javaClass.simpleName)
            )
            null
        }
    }

    companion object {
        /** Applies [header] to the Java source [text]. */
        fun apply(text: String, header: String, file: File): String {
            val step = LicenseHeaderStep.headerDelimiter(header, LicenseHeaderStep.DEFAULT_JAVA_HEADER_DELIMITER)
                .withYearMode(LicenseHeaderStep.YearMode.PRESERVE)
                .build()

            val formatter = SpotlessFormatter.builder()
                .lineEndingsPolicy(LineEnding.UNIX.createPolicy())
                .encoding(Charsets.UTF_8)
                .steps(listOf(step))
                .build()

            return formatter.use { it.compute(text, file) }
        }
    }
}
