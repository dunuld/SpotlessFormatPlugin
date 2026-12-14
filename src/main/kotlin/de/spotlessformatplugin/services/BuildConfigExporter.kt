package de.spotlessformatplugin.services

import de.spotlessformatplugin.services.formatters.EclipseFormatter
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import de.spotlessformatplugin.settings.SpotlessFormatSettings.FormatterType
import org.w3c.dom.Element
import org.w3c.dom.Text
import java.io.File
import java.io.StringWriter
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/** Build files the Spotless configuration can be exported to. */
enum class BuildTarget(val fileName: String) {
    GRADLE_KOTLIN("build.gradle.kts"),
    GRADLE_GROOVY("build.gradle"),
    MAVEN("pom.xml");

    val isGradle: Boolean get() = this != MAVEN
}

/**
 * The plugin settings to export, with all paths resolved to existing files.
 *
 * @property formatter `null` exports only the generic Spotless steps (mode *Generic Spotless steps*)
 * @property eclipseProfiles all profiles of [eclipseConfigFile]
 * @property eclipseProfile the profile the plugin uses (the selected one or the first)
 * @property removeUnusedImports Google/Palantir Java Format: remove unused imports and sort imports
 * @property licenseHeaderFile license header file applied to Java files (`licenseHeaderFile`)
 * @property missingFiles configured paths that do not point to an existing file (they are not exported)
 */
data class ExportSettings(
    val formatter: FormatterType?,
    val eclipseConfigFile: File? = null,
    val eclipseProfiles: List<String> = emptyList(),
    val eclipseProfile: String? = null,
    val importOrderFile: File? = null,
    val removeUnusedImports: Boolean = false,
    val googleJavaFormatVersion: String? = null,
    val palantirJavaFormatVersion: String? = null,
    val licenseHeaderFile: File? = null,
    val missingFiles: List<String> = emptyList()
) {
    /** Spotless rejects formatter XML files with more than one profile. */
    val hasMultipleProfiles: Boolean
        get() = formatter == FormatterType.ECLIPSE && eclipseProfiles.size > 1

    /** The plugin does not apply the Eclipse formatter without an XML file, Spotless `eclipse()` uses its defaults. */
    val eclipseWithoutConfigFile: Boolean
        get() = formatter == FormatterType.ECLIPSE && eclipseConfigFile == null

    /** Uses [file] (a single-profile copy of the formatter XML) instead of the configured formatter XML. */
    fun withSingleProfileFile(file: File): ExportSettings =
        copy(eclipseConfigFile = file, eclipseProfiles = listOfNotNull(eclipseProfile))
}

/** @property ratchetFrom only check files changed since this Git reference (`ratchetFrom`); `null` checks all files */
data class ExportOptions(val ratchetFrom: String? = null)

/** Replaces the text between [start] (inclusive) and [end] (exclusive) with [text]. */
data class TextEdit(val start: Int, val end: Int, val text: String)

sealed interface InsertResult {
    /**
     * @property edits non-overlapping edits of the original text
     * @property pluginAdded `false` for Gradle builds without a `plugins { }` block: the Spotless plugin must be
     * applied by hand
     */
    data class Inserted(val text: String, val edits: List<TextEdit>, val pluginAdded: Boolean) : InsertResult

    /** The build file already references Spotless; it is not modified. */
    data object AlreadyConfigured : InsertResult

    /** The build file could not be understood (e.g. malformed XML). */
    data class Failed(val reason: String) : InsertResult
}

/**
 * Generates the Spotless Java configuration that is equivalent to the plugin settings, for Gradle (Kotlin DSL and
 * Groovy) and Maven, and inserts it into a build file. Pure functions without IntelliJ dependencies, so that the
 * output can be tested against [BuildConfigDetector].
 */
object BuildConfigExporter {

    const val SPOTLESS_GRADLE_PLUGIN_ID = "com.diffplug.spotless"

    /** Latest release of the Spotless Gradle plugin (plugins.gradle.org) when this plugin version was built. */
    const val SPOTLESS_GRADLE_PLUGIN_VERSION = "8.12.0"

    const val SPOTLESS_MAVEN_GROUP_ID = "com.diffplug.spotless"
    const val SPOTLESS_MAVEN_ARTIFACT_ID = "spotless-maven-plugin"

    /** Latest release of the spotless-maven-plugin (Maven Central) when this plugin version was built. */
    const val SPOTLESS_MAVEN_PLUGIN_VERSION = "3.12.0"

    const val DEFAULT_RATCHET_FROM = "origin/main"

    private const val GRADLE_INDENT = "    "
    private const val MAVEN_INDENT = "  "

    // ------------------------------------------------------------------------------------------------- settings

    /**
     * Collects the export settings from the plugin [state]. Relative paths are resolved against [projectBasePath]
     * (like the plugin does, see [SpotlessPaths]).
     */
    fun settingsFrom(
        state: SpotlessFormatSettings.State,
        projectBasePath: String?,
        googleJavaFormatVersion: String? = null,
        palantirJavaFormatVersion: String? = null
    ): ExportSettings {
        val missing = mutableListOf<String>()
        fun existing(path: String): File? {
            val file = SpotlessPaths.resolve(projectBasePath, path) ?: return null
            if (!file.isFile) {
                missing += path.trim()
                return null
            }
            return file.absoluteFile.normalize()
        }

        // The license header is applied to Java files in every mode.
        val licenseHeader = existing(state.licenseHeaderPath)
        if (state.configurationMode == SpotlessFormatSettings.ConfigurationMode.SPOTLESS) {
            val importOrder = existing(state.spotlessConfigPath)
            return ExportSettings(formatter = null, importOrderFile = importOrder, licenseHeaderFile = licenseHeader, missingFiles = missing)
        }
        return when (state.formatterType) {
            FormatterType.ECLIPSE -> {
                val xml = existing(state.formatterXmlPath)
                val importOrder = existing(state.importOrderPath)
                val profiles = xml?.let { EclipseFormatter.getProfileNames(it) }.orEmpty()
                val profile = state.formatterProfile.takeIf { it.isNotBlank() && it in profiles } ?: profiles.firstOrNull()
                ExportSettings(
                    formatter = FormatterType.ECLIPSE,
                    eclipseConfigFile = xml,
                    eclipseProfiles = profiles,
                    eclipseProfile = profile,
                    importOrderFile = importOrder,
                    licenseHeaderFile = licenseHeader,
                    missingFiles = missing
                )
            }
            FormatterType.GOOGLE_JAVA_FORMAT -> ExportSettings(
                formatter = FormatterType.GOOGLE_JAVA_FORMAT,
                removeUnusedImports = state.gjfFixImports,
                googleJavaFormatVersion = googleJavaFormatVersion?.takeIf { VERSION.matches(it) },
                licenseHeaderFile = licenseHeader,
                missingFiles = missing
            )
            FormatterType.PALANTIR_JAVA_FORMAT -> ExportSettings(
                formatter = FormatterType.PALANTIR_JAVA_FORMAT,
                removeUnusedImports = state.palantirFixImports,
                palantirJavaFormatVersion = palantirJavaFormatVersion?.takeIf { VERSION.matches(it) },
                licenseHeaderFile = licenseHeader,
                missingFiles = missing
            )
        }
    }

    private val VERSION = Regex("""\d+(\.\d+)*([.-][\w.-]+)?""")

    // ----------------------------------------------------------------------------------------------- generation

    /**
     * The complete snippet for [target]: for Gradle the `plugins { }` entry and the `spotless { }` block, for Maven
     * the `<plugin>` element. Paths are relative to [buildDir], the directory of the build file.
     */
    fun generate(target: BuildTarget, settings: ExportSettings, buildDir: File, options: ExportOptions = ExportOptions()): String =
        if (target.isGradle) {
            val kotlin = target == BuildTarget.GRADLE_KOTLIN
            render(listOf(0 to "plugins {", 1 to gradlePluginLine(kotlin), 0 to "}"), "", GRADLE_INDENT) + "\n\n" +
                    render(gradleSpotlessBlock(kotlin, settings, buildDir, options), "", GRADLE_INDENT)
        } else {
            render(mavenPlugin(settings, buildDir, options), "", MAVEN_INDENT)
        }

    /** The line that applies the Spotless Gradle plugin in a `plugins { }` block. */
    fun gradlePluginLine(kotlin: Boolean): String =
        if (kotlin) {
            "id(\"$SPOTLESS_GRADLE_PLUGIN_ID\") version \"$SPOTLESS_GRADLE_PLUGIN_VERSION\""
        } else {
            "id '$SPOTLESS_GRADLE_PLUGIN_ID' version '$SPOTLESS_GRADLE_PLUGIN_VERSION'"
        }

    private fun gradleSpotlessBlock(kotlin: Boolean, settings: ExportSettings, buildDir: File, options: ExportOptions): List<Pair<Int, String>> {
        fun str(value: String) = if (kotlin) kotlinString(value) else groovyString(value)
        fun path(file: File) = str(relativePath(file, buildDir))

        val java = mutableListOf<String>()
        when (settings.formatter) {
            FormatterType.ECLIPSE -> {
                profileNote(settings)?.let { java += "// $it" }
                java += settings.eclipseConfigFile?.let { "eclipse().configFile(${path(it)})" } ?: "eclipse()"
                settings.importOrderFile?.let { java += "importOrderFile(${path(it)})" }
            }
            FormatterType.GOOGLE_JAVA_FORMAT -> {
                if (settings.removeUnusedImports) java += "removeUnusedImports()"
                val version = settings.googleJavaFormatVersion?.let(::str).orEmpty()
                java += "googleJavaFormat($version)" + if (settings.removeUnusedImports) ".reorderImports(true)" else ""
            }
            FormatterType.PALANTIR_JAVA_FORMAT -> {
                palantirImportsNote(settings)?.let { java += "// $it" }
                java += "palantirJavaFormat(${settings.palantirJavaFormatVersion?.let(::str).orEmpty()})"
            }
            null -> settings.importOrderFile?.let { java += "importOrderFile(${path(it)})" }
        }
        settings.licenseHeaderFile?.let { java += "licenseHeaderFile(${path(it)})" }
        java += "trimTrailingWhitespace()"
        java += "endWithNewline()"

        val lines = mutableListOf(0 to "spotless {")
        options.ratchetFrom?.let {
            lines += 1 to "ratchetFrom(${str(it)})"
            lines += 0 to ""
        }
        lines += 1 to "java {"
        java.forEach { lines += 2 to it }
        lines += 1 to "}"
        lines += 0 to "}"
        return lines
    }

    private fun mavenPlugin(settings: ExportSettings, buildDir: File, options: ExportOptions): List<Pair<Int, String>> {
        fun path(file: File) = xmlEscape(relativePath(file, buildDir))

        val java = mutableListOf<Pair<Int, String>>()
        fun importOrder(file: File) {
            java += 0 to "<importOrder>"
            java += 1 to "<file>${path(file)}</file>"
            java += 0 to "</importOrder>"
        }
        when (settings.formatter) {
            FormatterType.ECLIPSE -> {
                profileNote(settings)?.let { java += 0 to "<!-- ${it.replace("--", "- -")} -->" }
                val xml = settings.eclipseConfigFile
                if (xml == null) {
                    java += 0 to "<eclipse/>"
                } else {
                    java += 0 to "<eclipse>"
                    java += 1 to "<file>${path(xml)}</file>"
                    java += 0 to "</eclipse>"
                }
                settings.importOrderFile?.let(::importOrder)
            }
            FormatterType.GOOGLE_JAVA_FORMAT -> {
                if (settings.removeUnusedImports) java += 0 to "<removeUnusedImports/>"
                val children = listOfNotNull(
                    settings.googleJavaFormatVersion?.let { "<version>${xmlEscape(it)}</version>" },
                    "<reorderImports>true</reorderImports>".takeIf { settings.removeUnusedImports }
                )
                if (children.isEmpty()) {
                    java += 0 to "<googleJavaFormat/>"
                } else {
                    java += 0 to "<googleJavaFormat>"
                    children.forEach { java += 1 to it }
                    java += 0 to "</googleJavaFormat>"
                }
            }
            FormatterType.PALANTIR_JAVA_FORMAT -> {
                palantirImportsNote(settings)?.let { java += 0 to "<!-- ${it.replace("--", "- -")} -->" }
                val version = settings.palantirJavaFormatVersion
                if (version == null) {
                    java += 0 to "<palantirJavaFormat/>"
                } else {
                    java += 0 to "<palantirJavaFormat>"
                    java += 1 to "<version>${xmlEscape(version)}</version>"
                    java += 0 to "</palantirJavaFormat>"
                }
            }
            null -> settings.importOrderFile?.let(::importOrder)
        }
        settings.licenseHeaderFile?.let {
            java += 0 to "<licenseHeader>"
            java += 1 to "<file>${path(it)}</file>"
            java += 0 to "</licenseHeader>"
        }
        java += 0 to "<trimTrailingWhitespace/>"
        java += 0 to "<endWithNewline/>"

        val lines = mutableListOf(
            0 to "<plugin>",
            1 to "<groupId>$SPOTLESS_MAVEN_GROUP_ID</groupId>",
            1 to "<artifactId>$SPOTLESS_MAVEN_ARTIFACT_ID</artifactId>",
            1 to "<version>$SPOTLESS_MAVEN_PLUGIN_VERSION</version>",
            1 to "<configuration>"
        )
        options.ratchetFrom?.let { lines += 2 to "<ratchetFrom>${xmlEscape(it)}</ratchetFrom>" }
        lines += 2 to "<java>"
        java.forEach { lines += it.first + 3 to it.second }
        lines += 2 to "</java>"
        lines += 1 to "</configuration>"
        lines += 0 to "</plugin>"
        return lines
    }

    /** Spotless' palantirJavaFormat() always sorts imports and removes unused ones, unlike the plugin with the option off. */
    private fun palantirImportsNote(settings: ExportSettings): String? =
        if (settings.removeUnusedImports) {
            null
        } else {
            "Spotless' palantirJavaFormat() always sorts imports and removes unused imports (in the IDE plugin this option is off)."
        }

    private fun profileNote(settings: ExportSettings): String? {
        if (!settings.hasMultipleProfiles) return null
        val profile = settings.eclipseProfile.orEmpty().replace(Regex("""[\r\n]"""), " ")
        return "Spotless requires a formatter XML with a single profile, but this file has " +
                "${settings.eclipseProfiles.size}. The IDE plugin uses the profile \"$profile\"."
    }

    private fun render(lines: List<Pair<Int, String>>, baseIndent: String, unit: String): String =
        lines.joinToString("\n") { if (it.second.isEmpty()) "" else baseIndent + unit.repeat(it.first) + it.second }

    /** [file] relative to [baseDir] with `/` separators; absolute if it is on another file system root. */
    fun relativePath(file: File, baseDir: File): String {
        val target = file.absoluteFile.toPath().normalize()
        val base = baseDir.absoluteFile.toPath().normalize()
        val relative = try {
            base.relativize(target).toString()
        } catch (_: IllegalArgumentException) {
            target.toString()
        }
        return relative.ifEmpty { "." }.replace(File.separatorChar, '/')
    }

    internal fun kotlinString(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$") + "\""

    internal fun groovyString(value: String): String =
        "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"

    private fun xmlEscape(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    // ------------------------------------------------------------------------------------------------ insertion

    /**
     * Computes the edits that add the Spotless configuration to the build file [text]. Gradle: the plugin is added
     * to the `plugins { }` block (if there is one) and a `spotless { }` block is appended. Maven: the plugin is
     * added to `<build><plugins>` of the project (creating the elements if needed). Build files that already
     * reference Spotless are not modified.
     */
    fun insert(target: BuildTarget, text: String, settings: ExportSettings, buildDir: File, options: ExportOptions = ExportOptions()): InsertResult =
        if (target.isGradle) {
            insertGradle(target == BuildTarget.GRADLE_KOTLIN, text, settings, buildDir, options)
        } else {
            insertMaven(text, settings, buildDir, options)
        }

    /** Applies non-overlapping [edits] to [text]. */
    fun applyEdits(text: String, edits: List<TextEdit>): String {
        val builder = StringBuilder(text)
        edits.sortedByDescending { it.start }.forEach { builder.replace(it.start, it.end, it.text) }
        return builder.toString()
    }

    private fun insertGradle(kotlin: Boolean, text: String, settings: ExportSettings, buildDir: File, options: ExportOptions): InsertResult {
        if (BuildConfigDetector.stripComments(text).contains("spotless")) return InsertResult.AlreadyConfigured
        val masked = maskGradle(text)
        val unit = detectIndentUnit(text) ?: GRADLE_INDENT
        val edits = mutableListOf<TextEdit>()

        var pluginAdded = false
        val plugins = PLUGINS_BLOCK.findAll(masked).firstOrNull { braceDepth(masked, it.range.first) == 0 }
        if (plugins != null) {
            val open = plugins.range.last
            val close = findClosingBrace(masked, open)
            if (close < 0) return InsertResult.Failed("unbalanced braces in the plugins { } block")
            val blockIndent = lineIndent(text, plugins.range.first)
            val bodyIndent = text.substring(open + 1, close).lines().drop(1)
                .firstOrNull { it.isNotBlank() }
                ?.let { line -> line.takeWhile { it == ' ' || it == '\t' } }
                ?: (blockIndent + unit)
            edits += insertBeforeClosing(text, open, close, blockIndent, bodyIndent + gradlePluginLine(kotlin))
            pluginAdded = true
        }

        val block = render(gradleSpotlessBlock(kotlin, settings, buildDir, options), "", unit)
        val separator = when {
            text.isEmpty() || text.endsWith("\n\n") -> ""
            text.endsWith("\n") -> "\n"
            else -> "\n\n"
        }
        edits += TextEdit(text.length, text.length, separator + block + "\n")
        return InsertResult.Inserted(applyEdits(text, edits), edits, pluginAdded)
    }

    private val PLUGINS_BLOCK = Regex("""(?<![\w.$])plugins\s*\{""")

    private fun insertMaven(text: String, settings: ExportSettings, buildDir: File, options: ExportOptions): InsertResult {
        if (text.contains(SPOTLESS_MAVEN_ARTIFACT_ID)) return InsertResult.AlreadyConfigured
        val project = parseXmlOutline(text) ?: return InsertResult.Failed("pom.xml is not well-formed")
        if (project.name != "project" || project.selfClosing) return InsertResult.Failed("the root element is not <project>")

        val projectIndent = lineIndent(text, project.start)
        val unit = project.children.firstOrNull()
            ?.let { lineIndent(text, it.start).removePrefix(projectIndent) }
            ?.takeIf { it.isNotEmpty() && it.isBlank() && startsLine(text, project.children.first().start) }
            ?: MAVEN_INDENT
        val plugin = mavenPlugin(settings, buildDir, options)

        val build = project.children.firstOrNull { it.name == "build" }
        val plugins = build?.children?.firstOrNull { it.name == "plugins" }
        val edit = when {
            build == null -> {
                val indent = projectIndent + unit
                val content = listOf(indent + "<build>", indent + unit + "<plugins>") +
                        render(plugin, indent + unit + unit, unit) +
                        listOf(indent + unit + "</plugins>", indent + "</build>")
                insertBeforeClosing(text, project.openEnd - 1, project.closeStart, projectIndent, content.joinToString("\n"))
            }
            build.selfClosing -> return InsertResult.Failed("<build/> is empty")
            plugins == null -> {
                val buildIndent = lineIndent(text, build.start)
                val indent = buildIndent + unit
                val content = listOf(indent + "<plugins>") + render(plugin, indent + unit, unit) + listOf(indent + "</plugins>")
                insertBeforeClosing(text, build.openEnd - 1, build.closeStart, buildIndent, content.joinToString("\n"))
            }
            plugins.selfClosing -> return InsertResult.Failed("<plugins/> is empty")
            else -> {
                val pluginsIndent = lineIndent(text, plugins.start)
                insertBeforeClosing(text, plugins.openEnd - 1, plugins.closeStart, pluginsIndent, render(plugin, pluginsIndent + unit, unit))
            }
        }
        return InsertResult.Inserted(applyEdits(text, listOf(edit)), listOf(edit), pluginAdded = true)
    }

    /**
     * Inserts the (already indented) [content] lines before the closing bracket/tag at [close] of a block opened at
     * [open], whose own line is indented by [closingIndent]. If the closing token shares its line with other content
     * (`plugins { java }`), it is moved to its own line.
     */
    private fun insertBeforeClosing(text: String, open: Int, close: Int, closingIndent: String, content: String): TextEdit {
        val lineStart = text.lastIndexOf('\n', close - 1) + 1
        if (lineStart > open && text.substring(lineStart, close).isBlank()) {
            return TextEdit(lineStart, lineStart, content + "\n")
        }
        var start = close
        while (start > open + 1 && (text[start - 1] == ' ' || text[start - 1] == '\t')) start--
        return TextEdit(start, close, "\n" + content + "\n" + closingIndent)
    }

    private fun lineIndent(text: String, offset: Int): String {
        val lineStart = text.lastIndexOf('\n', offset - 1) + 1
        return text.substring(lineStart).takeWhile { it == ' ' || it == '\t' }
    }

    private fun startsLine(text: String, offset: Int): Boolean {
        val lineStart = text.lastIndexOf('\n', offset - 1) + 1
        return text.substring(lineStart, offset).isBlank()
    }

    /** The smallest indentation step used in [text] (a tab or 2-8 spaces); `null` if nothing is indented. */
    private fun detectIndentUnit(text: String): String? {
        val indents = text.lines().filter { it.isNotBlank() }.map { line -> line.takeWhile { it == ' ' || it == '\t' } }
        if (indents.any { it.startsWith("\t") }) return "\t"
        val smallest = indents.map { it.length }.filter { it > 0 }.minOrNull() ?: return null
        return " ".repeat(smallest.coerceIn(2, 8))
    }

    /** Replaces comments by spaces and the contents of string literals by `x`, keeping all offsets and newlines. */
    private fun maskGradle(source: String): String {
        val result = StringBuilder(source)
        var i = 0
        while (i < source.length) {
            when {
                source[i] == '"' || source[i] == '\'' -> {
                    val quote = source[i]
                    val triple = source.startsWith("$quote$quote$quote", i)
                    var j = i + if (triple) 3 else 1
                    while (j < source.length) {
                        if (triple && source.startsWith("$quote$quote$quote", j)) { j += 3; break }
                        if (!triple && source[j] == '\\') { j += 2; continue }
                        if (!triple && (source[j] == quote || source[j] == '\n')) { j++; break }
                        j++
                    }
                    val end = j.coerceAtMost(source.length)
                    for (k in i + 1 until end - 1) if (source[k] != '\n') result.setCharAt(k, 'x')
                    i = end
                }
                source.startsWith("//", i) -> {
                    while (i < source.length && source[i] != '\n') result.setCharAt(i++, ' ')
                }
                source.startsWith("/*", i) -> {
                    val end = source.indexOf("*/", i + 2).let { if (it < 0) source.length else it + 2 }
                    for (k in i until end) if (source[k] != '\n') result.setCharAt(k, ' ')
                    i = end
                }
                else -> i++
            }
        }
        return result.toString()
    }

    private fun braceDepth(masked: String, offset: Int): Int {
        var depth = 0
        for (i in 0 until offset) {
            when (masked[i]) {
                '{' -> depth++
                '}' -> depth--
            }
        }
        return depth
    }

    private fun findClosingBrace(masked: String, open: Int): Int {
        var depth = 0
        for (i in open until masked.length) {
            when (masked[i]) {
                '{' -> depth++
                '}' -> if (--depth == 0) return i
            }
        }
        return -1
    }

    /** An element of a minimal XML outline with the offsets of its tags. */
    private class XmlElement(val name: String, val start: Int, val openEnd: Int, val selfClosing: Boolean) {
        var closeStart: Int = -1
        val children = mutableListOf<XmlElement>()
    }

    /** Parses the element structure of [text] (skipping comments, CDATA, processing instructions and DOCTYPE). */
    private fun parseXmlOutline(text: String): XmlElement? {
        val stack = ArrayDeque<XmlElement>()
        var root: XmlElement? = null
        var i = 0
        while (true) {
            val lt = text.indexOf('<', i)
            if (lt < 0) break
            fun skipTo(terminator: String, from: Int): Int {
                val end = text.indexOf(terminator, from)
                return if (end < 0) -1 else end + terminator.length
            }
            i = when {
                text.startsWith("<!--", lt) -> skipTo("-->", lt + 4)
                text.startsWith("<![CDATA[", lt) -> skipTo("]]>", lt + 9)
                text.startsWith("<?", lt) -> skipTo("?>", lt + 2)
                text.startsWith("<!", lt) -> skipTo(">", lt + 2)
                text.startsWith("</", lt) -> {
                    val end = text.indexOf('>', lt)
                    if (end < 0) return null
                    val element = stack.removeLastOrNull() ?: return null
                    if (element.name != text.substring(lt + 2, end).trim()) return null
                    element.closeStart = lt
                    end + 1
                }
                else -> {
                    var j = lt + 1
                    var quote: Char? = null
                    while (j < text.length) {
                        val c = text[j]
                        if (quote != null) {
                            if (c == quote) quote = null
                        } else if (c == '"' || c == '\'') {
                            quote = c
                        } else if (c == '>') {
                            break
                        }
                        j++
                    }
                    if (j >= text.length) return null
                    val name = text.substring(lt + 1, j).takeWhile { !it.isWhitespace() && it != '/' }
                    if (name.isEmpty()) return null
                    val element = XmlElement(name, lt, j + 1, selfClosing = text[j - 1] == '/')
                    val parent = stack.lastOrNull()
                    if (parent == null) {
                        if (root != null) return null
                        root = element
                    } else {
                        parent.children += element
                    }
                    if (!element.selfClosing) stack.addLast(element)
                    j + 1
                }
            }
            if (i < 0) return null
        }
        return if (stack.isEmpty()) root else null
    }

    // ------------------------------------------------------------------------------------- single-profile copy

    /** File name for a copy of [xml] that only contains [profile], e.g. `eclipse-formatter-MyProfile.xml`. */
    fun singleProfileFileName(xml: File, profile: String): String =
        xml.nameWithoutExtension + "-" + profile.replace(Regex("""[^A-Za-z0-9._-]+"""), "_").trim('_').ifEmpty { "profile" } + ".xml"

    /**
     * Returns a copy of the Eclipse formatter [xml] that only contains [profile], as Spotless requires a single
     * profile per formatter file.
     */
    fun singleProfileXml(xml: File, profile: String): String {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isExpandEntityReferences = false
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        val document = factory.newDocumentBuilder().apply { setErrorHandler(null) }.parse(xml)
        val root = document.documentElement
        require(root.tagName == "profiles") { "${xml.name} is not an Eclipse formatter profile file" }

        val profiles = (0 until root.childNodes.length).map { root.childNodes.item(it) }
            .filterIsInstance<Element>().filter { it.tagName == "profile" }
        require(profiles.any { it.getAttribute("name") == profile }) { "profile \"$profile\" not found in ${xml.name}" }
        profiles.filter { it.getAttribute("name") != profile }.forEach { element ->
            (element.previousSibling as? Text)?.takeIf { it.data.isBlank() }?.let { root.removeChild(it) }
            root.removeChild(element)
        }

        val transformerFactory = TransformerFactory.newInstance()
        transformerFactory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        runCatching { transformerFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "") }
        runCatching { transformerFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "") }
        val transformer = transformerFactory.newTransformer()
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes")
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8")
        val writer = StringWriter()
        transformer.transform(DOMSource(document), StreamResult(writer))
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>\n" + writer.toString().trim() + "\n"
    }
}
