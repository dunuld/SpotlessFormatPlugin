package de.spotlessformatplugin.services.formatters

import com.google.googlejavaformat.java.Formatter
import com.google.common.collect.Range
import com.google.googlejavaformat.java.FormatterException
import com.google.googlejavaformat.java.JavaFormatterOptions
import com.intellij.openapi.vfs.VirtualFile
import de.spotlessformatplugin.SpotlessBundle
import de.spotlessformatplugin.services.JdkCompilerAccess
import de.spotlessformatplugin.services.SpotlessNotifier
import de.spotlessformatplugin.settings.SpotlessFormatSettings

/** Formats Java files with the google-java-format version bundled with the plugin. */
class GoogleJavaFormatFormatter(private val notifier: SpotlessNotifier) {

    /**
     * google-java-format's formatter is immutable and thread-safe, so one instance is reused. It is created lazily
     * after [JdkCompilerAccess.ensureAccess] succeeded (a failed creation is retried on the next call).
     */
    private val formatter by lazy { Formatter() }

    /**
     * @param changedLines if not `null`, only these lines are formatted (google-java-format with character ranges).
     * Removing unused imports and sorting imports still works on the whole file.
     * @return the formatted text or `null` if the file was skipped or formatting failed.
     */
    fun format(
        virtualFile: VirtualFile,
        text: String,
        settings: SpotlessFormatSettings.State,
        changedLines: List<LineRange>? = null
    ): String? {
        if (!virtualFile.extension.equals("java", ignoreCase = true)) {
            notifier.notifyWarning(SpotlessBundle.message("notification.gjf.java.only", virtualFile.name))
            return null
        }

        try {
            JdkCompilerAccess.ensureAccess(Formatter::class.java)
        } catch (e: IllegalStateException) {
            notifier.notifyError(
                SpotlessBundle.message("notification.gjf.access.failed", e.message ?: "", JdkCompilerAccess.MANUAL_VM_OPTIONS)
            )
            return null
        }

        return try {
            val formatted = when {
                changedLines != null -> formatChangedLines(formatter, text, changedLines, settings.gjfFixImports)
                settings.gjfFixImports -> formatter.formatSourceAndFixImports(text)
                else -> formatter.formatSource(text)
            }
            notifier.notifySuccess(SpotlessBundle.message("notification.success.gjf", virtualFile.name, BUNDLED_VERSION))
            formatted
        } catch (e: FormatterException) {
            notifier.notifyError(SpotlessBundle.message("notification.gjf.syntax.error", virtualFile.name, e.message ?: ""))
            null
        } catch (e: LinkageError) {
            notifier.notifyError(SpotlessBundle.message("notification.formatting.failed", virtualFile.name, e.toString()))
            null
        } catch (e: RuntimeException) {
            notifier.notifyError(SpotlessBundle.message("notification.formatting.failed", virtualFile.name, e.message ?: e.javaClass.simpleName))
            null
        }
    }

    companion object {
        /**
         * Formats only the character regions of [changedLines] (trailing whitespace and the final newline are handled
         * like the generic steps), then optionally fixes imports on the whole file.
         */
        internal fun formatChangedLines(formatter: Formatter, text: String, changedLines: List<LineRange>, fixImports: Boolean): String {
            if (ChangedLines.normalize(changedLines, ChangedLines.lineCount(text)).isEmpty()) return text
            val wholeFileSteps: List<(String) -> String> =
                if (fixImports) listOf { source -> Formatter.fixImports(source, JavaFormatterOptions.Style.GOOGLE, true, true) } else emptyList()
            return ChangedLines.format(
                text,
                changedLines,
                formatRegions = { source, regions ->
                    formatter.formatSource(source, regions.map { Range.closedOpen(it.first, it.last + 1) })
                },
                wholeFileSteps = wholeFileSteps
            )
        }

        /** Version of the bundled google-java-format library. */
        val BUNDLED_VERSION: String by lazy {
            Formatter::class.java.`package`?.implementationVersion ?: versionFromGjf() ?: "unknown"
        }

        /** The plugin class loader does not expose JAR manifest data, so ask google-java-format itself. */
        private fun versionFromGjf(): String? = try {
            val versionClass = Class.forName("com.google.googlejavaformat.java.GoogleJavaFormatVersion", true, Formatter::class.java.classLoader)
            val method = versionClass.getDeclaredMethod("version")
            method.isAccessible = true
            (method.invoke(null) as? String)?.takeIf { it.isNotBlank() }
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }
}
