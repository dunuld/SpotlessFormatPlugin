package de.spotlessformatplugin.services.formatters

import com.diffplug.spotless.Formatter as SpotlessFormatter
import com.diffplug.spotless.FormatterStep
import com.diffplug.spotless.LineEnding
import com.diffplug.spotless.generic.EndWithNewlineStep
import com.diffplug.spotless.generic.TrimTrailingWhitespaceStep
import com.diffplug.spotless.java.ImportOrderStep
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import de.spotlessformatplugin.SpotlessBundle
import de.spotlessformatplugin.services.SpotlessNotifier
import de.spotlessformatplugin.services.SpotlessPaths
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import org.eclipse.jdt.core.JavaCore
import org.eclipse.jdt.core.ToolFactory
import org.eclipse.jdt.core.formatter.CodeFormatter
import org.eclipse.jdt.core.formatter.DefaultCodeFormatterConstants
import org.eclipse.jface.text.Document
import org.eclipse.jface.text.IRegion
import org.eclipse.jface.text.Region
import org.w3c.dom.Element
import java.io.File
import java.util.Properties
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Formats Java files with the Eclipse JDT formatter and an optional import order. Other file types only get the
 * generic steps (trailing whitespace, final newline) - the Eclipse XML is not applied to them.
 */
class EclipseFormatter(
    private val project: Project,
    private val notifier: SpotlessNotifier
) : AutoCloseable {

    /** Reuses parsed configurations and Spotless formatters as long as the settings and configuration files are unchanged. */
    private val cache = FormatterCache<CacheKey, SpotlessFormatter>()

    /** Number of formatters built so far (for tests). */
    internal val formatterCreations: Int get() = cache.creations

    /**
     * @param javaRelease Java feature release of the file's module (e.g. 21); used as source level for parsing when
     * the formatter configuration does not define one.
     * @param changedLines if not `null`, only these lines are formatted (see [formatChangedLines]).
     * @return the formatted text or `null` if formatting failed (the user has been notified).
     */
    fun format(
        virtualFile: VirtualFile,
        text: String,
        settings: SpotlessFormatSettings.State,
        javaRelease: Int? = null,
        changedLines: List<LineRange>? = null
    ): String? {
        val isJava = virtualFile.extension.equals("java", ignoreCase = true)

        return try {
            if (changedLines != null) {
                val formatted = formatChangedLines(virtualFile, text, settings, javaRelease, changedLines, isJava)
                notifier.notifySuccess(SpotlessBundle.message("notification.success.eclipse", virtualFile.name))
                return formatted
            }

            val xmlFile = if (isJava) FileStamp.of(SpotlessPaths.resolve(project, settings.formatterXmlPath)) else null
            val importOrderFile = if (isJava) FileStamp.of(SpotlessPaths.resolve(project, settings.importOrderPath)) else null
            // Spotless `eclipse()` without a configuration file (read from the build file) uses the Eclipse defaults.
            val eclipseDefaults = isJava && xmlFile == null && settings.fromBuildConfiguration
            val applyJdt = xmlFile != null || eclipseDefaults
            val key = CacheKey(
                formatterXml = xmlFile,
                eclipseDefaults = eclipseDefaults,
                // The profile and Java release only matter if a formatter configuration is applied.
                profile = settings.formatterProfile.takeIf { xmlFile != null },
                javaRelease = javaRelease.takeIf { applyJdt },
                importOrder = importOrderFile,
                // An import order from the build file is only used if no import order file applies.
                inlineImportOrder = settings.inlineImportOrder?.toList().takeIf { isJava && importOrderFile == null }
            )

            val formatted = cache.use(key, { createFormatter(key) }) { it.compute(text, File(virtualFile.path)) }
            notifier.notifySuccess(SpotlessBundle.message("notification.success.eclipse", virtualFile.name))
            formatted
        } catch (e: EclipseFormatException) {
            notifier.notifyError(SpotlessBundle.message("notification.eclipse.parse.failed", virtualFile.name, e.sourceLevel))
            null
        } catch (e: Exception) {
            notifier.notifyError(SpotlessBundle.message("notification.formatting.failed", virtualFile.name, e.message ?: e.javaClass.simpleName))
            null
        }
    }

    /**
     * Formats only [changedLines]: Eclipse JDT gets the regions of the changed lines, trailing whitespace is only
     * trimmed on changed lines and the final newline is only fixed if the end of the file changed. The import order
     * step always works on the whole file, because imports form one block that cannot be sorted partially.
     */
    private fun formatChangedLines(
        virtualFile: VirtualFile,
        text: String,
        settings: SpotlessFormatSettings.State,
        javaRelease: Int?,
        changedLines: List<LineRange>,
        isJava: Boolean
    ): String {
        if (!isJava) return ChangedLines.format(text, changedLines)

        // Same steps as createFormatter(), including the settings read from the build file.
        val xmlFile = SpotlessPaths.resolve(project, settings.formatterXmlPath)
        val jdtStep = when {
            xmlFile != null && xmlFile.isFile -> EclipseJdtStep(parseEclipseSettings(xmlFile, settings.formatterProfile), javaRelease)
            // Spotless `eclipse()` without a configuration file (read from the build file) uses the Eclipse defaults.
            settings.fromBuildConfiguration -> EclipseJdtStep(emptyMap(), javaRelease)
            else -> null
        }
        val importOrderFile = SpotlessPaths.resolve(project, settings.importOrderPath)
        val inlineImportOrder = settings.inlineImportOrder
        val importOrderStep = when {
            importOrderFile != null && importOrderFile.isFile -> ImportOrderStep.forJava().createFrom(importOrderFile)
            inlineImportOrder != null -> ImportOrderStep.forJava().createFrom(*inlineImportOrder.toTypedArray())
            else -> null
        }

        val file = File(virtualFile.path)
        val formatRegions: ((String, List<IntRange>) -> String)? = jdtStep?.let { step ->
            { source: String, regions: List<IntRange> -> step.formatRegions(source, regions) }
        }
        val wholeFileSteps: List<(String) -> String> = listOfNotNull(importOrderStep?.let { step ->
            { source: String -> step.format(source, file) ?: source }
        })
        try {
            return ChangedLines.format(text, changedLines, formatRegions, wholeFileSteps)
        } finally {
            importOrderStep?.close()
        }
    }

    /** Closes the cached formatters. */
    override fun close() = cache.close()

    /** Everything a cached formatter depends on; file stamps make sure changed configuration files are re-read. */
    private data class CacheKey(
        val formatterXml: FileStamp?,
        val eclipseDefaults: Boolean,
        val profile: String?,
        val javaRelease: Int?,
        val importOrder: FileStamp?,
        val inlineImportOrder: List<String>?
    )

    private fun createFormatter(key: CacheKey): SpotlessFormatter {
        val steps = mutableListOf<FormatterStep>()
        val xml = key.formatterXml
        if (xml != null) {
            steps.add(EclipseJdtStep(parseEclipseSettings(File(xml.path), key.profile), key.javaRelease))
        } else if (key.eclipseDefaults) {
            steps.add(EclipseJdtStep(emptyMap(), key.javaRelease))
        }
        val importOrder = key.importOrder
        val inlineImportOrder = key.inlineImportOrder
        if (importOrder != null) {
            steps.add(ImportOrderStep.forJava().createFrom(File(importOrder.path)))
        } else if (inlineImportOrder != null) {
            steps.add(ImportOrderStep.forJava().createFrom(*inlineImportOrder.toTypedArray()))
        }
        steps.add(TrimTrailingWhitespaceStep.create())
        steps.add(EndWithNewlineStep.create())

        return SpotlessFormatter.builder()
            .lineEndingsPolicy(LineEnding.UNIX.createPolicy())
            .encoding(Charsets.UTF_8)
            .steps(steps)
            .build()
    }

    private class EclipseFormatException(val sourceLevel: String) : RuntimeException()

    private class EclipseJdtStep(
        options: Map<String, String>,
        javaRelease: Int?
    ) : FormatterStep {
        private val sourceLevel = javaSourceLevel(javaRelease)

        /** Merged once per (cached) step; a new JDT code formatter is created per call since it is not thread-safe. */
        private val formatterOptions: Map<String, String> = HashMap<String, String>().apply {
            DefaultCodeFormatterConstants.getEclipseDefaultSettings()?.forEach { (key, value) ->
                if (key != null && value != null) this[key] = value
            }
            putAll(options)
            putIfAbsent(JavaCore.COMPILER_SOURCE, sourceLevel)
            putIfAbsent(JavaCore.COMPILER_COMPLIANCE, sourceLevel)
            putIfAbsent(JavaCore.COMPILER_CODEGEN_TARGET_PLATFORM, sourceLevel)
        }

        override fun getName(): String = "eclipse jdt formatter"

        override fun format(rawUnix: String, file: File): String = formatRegions(rawUnix, null)

        /** Formats the whole text, or only the given character regions (sorted, non-overlapping). */
        fun formatRegions(rawUnix: String, regions: List<IntRange>?): String {
            val codeFormatter = ToolFactory.createCodeFormatter(HashMap(formatterOptions))
            val kind = CodeFormatter.K_COMPILATION_UNIT or CodeFormatter.F_INCLUDE_COMMENTS
            val textEdit = if (regions == null) {
                codeFormatter.format(kind, rawUnix, 0, rawUnix.length, 0, "\n")
            } else {
                // Eclipse only applies whitespace edits that lie completely inside a region, and the indentation of
                // a line belongs to the whitespace after the previous token. So each region starts before the
                // preceding line break and its trailing spaces (which are removed as well).
                val eclipseRegions = regions.map {
                    var start = it.first
                    if (start > 0 && rawUnix[start - 1] == '\n') {
                        start--
                        while (start > 0 && (rawUnix[start - 1] == ' ' || rawUnix[start - 1] == '\t')) start--
                    }
                    Region(start, it.last + 1 - start)
                }.toTypedArray<IRegion>()
                codeFormatter.format(kind, rawUnix, eclipseRegions, 0, "\n")
            } ?: throw EclipseFormatException(formatterOptions[JavaCore.COMPILER_SOURCE] ?: sourceLevel)

            val document = Document(rawUnix)
            textEdit.apply(document)
            return document.get()
        }

        override fun close() {}
    }

    companion object {
        private const val FALLBACK_JAVA_RELEASE = 17

        /** Maps a Java feature release to an Eclipse source level, capped at the newest level JDT supports. */
        fun javaSourceLevel(javaRelease: Int?): String {
            val latest = JavaCore.latestSupportedJavaVersion()
            val latestRelease = latest.removePrefix("1.").toIntOrNull() ?: FALLBACK_JAVA_RELEASE
            val release = (javaRelease ?: FALLBACK_JAVA_RELEASE).coerceAtMost(latestRelease)
            return if (release <= 8) "1.$release" else release.toString()
        }

        fun getProfileNames(file: File): List<String> {
            if (!file.isFile || file.length() == 0L) return emptyList()
            return try {
                val doc = parseXmlDocument(file)
                val profiles = doc.getElementsByTagName("profile")
                (0 until profiles.length).mapNotNull { i ->
                    profiles.item(i).attributes?.getNamedItem("name")?.nodeValue?.takeIf { it.isNotBlank() }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun parseEclipseSettings(file: File, profileName: String? = null): Map<String, String> {
            if (!file.isFile || file.length() == 0L) return emptyMap()
            return try {
                parseXmlSettings(file, profileName)
            } catch (_: Exception) {
                parsePropertiesSettings(file)
            }
        }

        private fun parseXmlSettings(file: File, profileName: String?): Map<String, String> {
            val doc = parseXmlDocument(file)
            val profiles = doc.getElementsByTagName("profile")
            val scope: Element = if (profiles.length > 0) {
                val named = if (!profileName.isNullOrBlank()) {
                    (0 until profiles.length).map { profiles.item(it) }
                        .firstOrNull { it.attributes?.getNamedItem("name")?.nodeValue == profileName }
                } else {
                    null
                }
                (named ?: profiles.item(0)) as? Element ?: return emptyMap()
            } else {
                doc.documentElement
            }

            val options = mutableMapOf<String, String>()
            val settings = scope.getElementsByTagName("setting")
            for (i in 0 until settings.length) {
                val attributes = settings.item(i).attributes
                val id = attributes?.getNamedItem("id")?.nodeValue
                val value = attributes?.getNamedItem("value")?.nodeValue
                if (id != null && value != null) options[id] = value
            }
            return options
        }

        private fun parsePropertiesSettings(file: File): Map<String, String> = try {
            val properties = Properties()
            file.inputStream().use { properties.load(it) }
            properties.entries.associate { (key, value) -> key.toString() to value.toString() }
        } catch (_: Exception) {
            emptyMap()
        }

        private fun parseXmlDocument(file: File): org.w3c.dom.Document {
            val factory = DocumentBuilderFactory.newInstance()
            try {
                factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            } catch (_: Exception) {
            }
            val builder = factory.newDocumentBuilder()
            builder.setErrorHandler(null)
            return builder.parse(file)
        }
    }
}
