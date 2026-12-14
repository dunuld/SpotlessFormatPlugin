package de.spotlessformatplugin.services.formatters

import com.intellij.openapi.vfs.VirtualFile
import com.palantir.javaformat.java.Formatter
import com.palantir.javaformat.java.FormatterException
import com.palantir.javaformat.java.JavaFormatterOptions
import de.spotlessformatplugin.SpotlessBundle
import de.spotlessformatplugin.services.JdkCompilerAccess
import de.spotlessformatplugin.services.SpotlessNotifier
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import java.util.jar.Manifest

/** Formats Java files with the palantir-java-format version bundled with the plugin (Palantir style). */
class PalantirJavaFormatFormatter(private val notifier: SpotlessNotifier) {

    /** @return the formatted text or `null` if the file was skipped or formatting failed. */
    fun format(virtualFile: VirtualFile, text: String, settings: SpotlessFormatSettings.State): String? {
        if (!virtualFile.extension.equals("java", ignoreCase = true)) {
            notifier.notifyWarning(SpotlessBundle.message("notification.palantir.java.only", virtualFile.name))
            return null
        }

        try {
            JdkCompilerAccess.ensureAccess(Formatter::class.java)
        } catch (e: IllegalStateException) {
            notifier.notifyError(
                SpotlessBundle.message("notification.palantir.access.failed", e.message ?: "", JdkCompilerAccess.MANUAL_VM_OPTIONS)
            )
            return null
        }

        return try {
            val formatter = Formatter.createFormatter(
                JavaFormatterOptions.builder().style(JavaFormatterOptions.Style.PALANTIR).build()
            )
            val formatted = if (settings.palantirFixImports) formatter.formatSourceAndFixImports(text) else formatter.formatSource(text)
            notifier.notifySuccess(SpotlessBundle.message("notification.success.palantir", virtualFile.name, BUNDLED_VERSION))
            formatted
        } catch (e: FormatterException) {
            notifier.notifyError(SpotlessBundle.message("notification.palantir.syntax.error", virtualFile.name, e.message ?: ""))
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
        /** Version of the bundled palantir-java-format library. */
        val BUNDLED_VERSION: String by lazy {
            Formatter::class.java.`package`?.implementationVersion ?: versionFromManifest() ?: "unknown"
        }

        /** The plugin class loader does not expose JAR manifest data through [Package], so read the JAR's manifest. */
        private fun versionFromManifest(): String? = try {
            val classUrl = Formatter::class.java.getResource("Formatter.class")?.toString()
            val jarPrefix = classUrl?.takeIf { it.startsWith("jar:") }?.substringBefore("!/", missingDelimiterValue = "")
            if (jarPrefix.isNullOrEmpty()) {
                null
            } else {
                java.net.URI("$jarPrefix!/META-INF/MANIFEST.MF").toURL().openConnection().apply { useCaches = false }
                    .getInputStream().use { Manifest(it) }
                    .mainAttributes.getValue("Implementation-Version")?.takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }
}
