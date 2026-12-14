package de.spotlessformatplugin.services

import de.spotlessformatplugin.settings.SpotlessFormatSettings
import org.w3c.dom.Element
import java.io.File
import java.nio.file.Path
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/** Spotless Java configuration read from a build file. All files are absolute and exist. */
data class BuildJavaConfig(
    val buildFile: File,
    val formatter: SpotlessFormatSettings.FormatterType,
    /** Eclipse formatter settings; `null` means the Eclipse defaults (Spotless `eclipse()` without a file). */
    val eclipseConfigFile: File? = null,
    val importOrderFile: File? = null,
    /** Inline import order (`importOrder("java", "javax")`); an empty list is Spotless' default order. */
    val importOrder: List<String>? = null,
    val removeUnusedImports: Boolean = false,
    /** Java steps of the build file that the plugin does not apply (e.g. `licenseHeader`). */
    val ignoredSteps: List<String> = emptyList()
) {
    /** Returns a copy of [state] whose formatter settings are replaced by this build configuration. */
    fun applyTo(state: SpotlessFormatSettings.State): SpotlessFormatSettings.State = state.copy().also {
        it.configurationMode = SpotlessFormatSettings.ConfigurationMode.FORMATTER
        it.formatterType = formatter
        it.formatterXmlPath = eclipseConfigFile?.absolutePath.orEmpty()
        it.formatterProfile = ""
        it.importOrderPath = importOrderFile?.absolutePath.orEmpty()
        it.inlineImportOrder = if (importOrderFile == null) importOrder else null
        it.gjfFixImports = removeUnusedImports
        // Spotless' palantirJavaFormat() always sorts imports and removes unused imports.
        if (formatter == SpotlessFormatSettings.FormatterType.PALANTIR_JAVA_FORMAT) it.palantirFixImports = true
        it.fromBuildConfiguration = true
    }
}

sealed interface BuildConfigDetection {
    /** A supported Spotless Java configuration was found. */
    data class Detected(val config: BuildJavaConfig) : BuildConfigDetection

    /**
     * Spotless is configured in [buildFile], but not in a way the plugin understands. If [searchParent] is set, the
     * build file only references Spotless and the configuration may still be found in a parent build file.
     */
    data class Unsupported(val buildFile: File, val reason: String, val searchParent: Boolean = false) : BuildConfigDetection

    /** No build file with a Spotless Java configuration was found. */
    data object NotFound : BuildConfigDetection
}

/**
 * Detects the Spotless Java configuration of a Maven or Gradle build without running the build.
 *
 * - **Maven**: `pom.xml` is parsed (XXE disabled) for the `spotless-maven-plugin` and its `<java>` configuration
 *   (`<eclipse><file>`, `<googleJavaFormat/>`, `<palantirJavaFormat/>`, `<importOrder><file>|<order>`, `<removeUnusedImports/>`).
 *   `${basedir}`, `${project.basedir}` and simple properties of the same POM are expanded.
 * - **Gradle**: `build.gradle` / `build.gradle.kts` are scanned statically for a literal
 *   `spotless { java { ... } }` block (`eclipse().configFile("...")`, `googleJavaFormat()`, `palantirJavaFormat()`, `importOrderFile("...")`,
 *   `importOrder("a", "b")`, `removeUnusedImports()`). Only string literals, `file("...")`,
 *   `rootProject.file("...")` and `$rootDir` / `$projectDir` are understood. Anything else (variables, script
 *   plugins, convention plugins, `apply from:`) is reported as [BuildConfigDetection.Unsupported].
 *
 * Relative paths are resolved against the directory of the build file (`rootProject.file` and `$rootDir` against the
 * Gradle root project, i.e. the closest directory with a `settings.gradle(.kts)`).
 */
object BuildConfigDetector {

    private const val SPOTLESS_MAVEN_PLUGIN = "spotless-maven-plugin"
    private val BUILD_FILE_NAMES = listOf("pom.xml", "build.gradle.kts", "build.gradle")
    private val GRADLE_SETTINGS_FILE_NAMES = listOf("settings.gradle.kts", "settings.gradle")

    /** Java formatter steps of Spotless that the plugin cannot run. */
    private val UNSUPPORTED_FORMATTERS = listOf("prettier", "cleanthat", "greclipse")

    /** Generic steps that the plugin always applies to Java files. */
    private val GENERIC_STEPS = listOf("trimTrailingWhitespace", "endWithNewline")

    /**
     * Searches upwards from [startDir] for a build file with a Spotless Java configuration, but never above
     * [boundary] (normally the project root). Without a boundary only [startDir] is checked. Build files without a
     * Spotless Java configuration (or that only apply the Spotless plugin) are skipped, so a module can inherit the
     * configuration of its parent; the first unsupported configuration ends the search.
     */
    fun detect(startDir: File, boundary: File?): BuildConfigDetection {
        val boundaryPath = boundary?.toNormalizedPath()
        var firstUnsupported: BuildConfigDetection.Unsupported? = null
        var next: File? = startDir.absoluteFile
        while (next != null) {
            val dir: File = next
            for (name in BUILD_FILE_NAMES) {
                val buildFile = File(dir, name)
                if (!buildFile.isFile) continue
                when (val result = detectInBuildFile(buildFile, boundary)) {
                    is BuildConfigDetection.Detected -> return result
                    is BuildConfigDetection.Unsupported -> {
                        if (!result.searchParent) return result
                        if (firstUnsupported == null) firstUnsupported = result
                    }
                    BuildConfigDetection.NotFound -> {}
                }
            }
            val dirPath = dir.toNormalizedPath()
            if (boundaryPath == null || dirPath == boundaryPath || !dirPath.startsWith(boundaryPath)) break
            next = dir.parentFile
        }
        return firstUnsupported ?: BuildConfigDetection.NotFound
    }

    /** Detects the configuration of a single build file (`pom.xml`, `build.gradle` or `build.gradle.kts`). */
    fun detectInBuildFile(buildFile: File, boundary: File? = null): BuildConfigDetection = try {
        if (buildFile.name == "pom.xml") {
            detectMaven(buildFile)
        } else {
            detectGradle(buildFile, gradleRootDir(buildFile.absoluteFile.parentFile, boundary))
        }
    } catch (e: Exception) {
        BuildConfigDetection.Unsupported(buildFile, "could not be read (${e.message ?: e.javaClass.simpleName})")
    }

    // ------------------------------------------------------------------------------------------------------ Maven

    fun detectMaven(pom: File): BuildConfigDetection {
        val document = parseXml(pom)
        val baseDir = pom.absoluteFile.parentFile
        val properties = mavenProperties(document.documentElement, baseDir)

        val java = document.getElementsByTagName("plugin").elements()
            .filter { childText(it, "artifactId") == SPOTLESS_MAVEN_PLUGIN }
            .flatMap { plugin -> plugin.getElementsByTagName("java").elements() }
            .firstOrNull { (it.parentNode as? Element)?.tagName == "configuration" }
            ?: return BuildConfigDetection.NotFound

        fun unsupported(reason: String) = BuildConfigDetection.Unsupported(pom, reason)
        fun resolve(element: Element, tag: String): Result<File?> {
            val raw = childText(element, tag) ?: return Result.success(null)
            val expanded = expandMavenProperties(raw, properties)
                ?: return Result.failure(IllegalArgumentException("unresolved property in <$tag>$raw</$tag>"))
            return existingFile(baseDir, expanded)
        }

        var formatter: SpotlessFormatSettings.FormatterType? = null
        var eclipseFile: File? = null
        var importOrderFile: File? = null
        var importOrder: List<String>? = null
        var removeUnusedImports = false
        val ignored = mutableListOf<String>()

        for (step in java.childNodes.elements()) {
            when (val name = step.tagName) {
                "eclipse" -> {
                    if (formatter != null) return unsupported("more than one Java formatter is configured")
                    formatter = SpotlessFormatSettings.FormatterType.ECLIPSE
                    eclipseFile = resolve(step, "file").getOrElse { return unsupported(it.message!!) }
                }
                "googleJavaFormat" -> {
                    if (formatter != null) return unsupported("more than one Java formatter is configured")
                    val style = childText(step, "style")
                    if (style != null && !style.equals("GOOGLE", ignoreCase = true)) {
                        return unsupported("Google Java Format style $style is not supported")
                    }
                    formatter = SpotlessFormatSettings.FormatterType.GOOGLE_JAVA_FORMAT
                }
                "palantirJavaFormat" -> {
                    if (formatter != null) return unsupported("more than one Java formatter is configured")
                    val style = childText(step, "style")
                    if (style != null && !style.equals("PALANTIR", ignoreCase = true)) {
                        return unsupported("Palantir Java Format style $style is not supported")
                    }
                    formatter = SpotlessFormatSettings.FormatterType.PALANTIR_JAVA_FORMAT
                }
                "importOrder" -> {
                    importOrderFile = resolve(step, "file").getOrElse { return unsupported(it.message!!) }
                    if (importOrderFile == null) importOrder = parseOrder(childText(step, "order"))
                }
                "removeUnusedImports" -> removeUnusedImports = true
                // Applied by the plugin anyway (whitespace steps of the Eclipse formatter and the generic mode).
                in GENERIC_STEPS -> {}
                in UNSUPPORTED_FORMATTERS -> return unsupported("the Java formatter <$name> is not supported")
                else -> ignored += name
            }
        }
        return finish(pom, formatter, eclipseFile, importOrderFile, importOrder, removeUnusedImports, ignored)
    }

    private fun parseOrder(order: String?): List<String> =
        order?.split(',')?.map { it.trim() }?.dropLastWhile { it.isEmpty() }.orEmpty()

    private fun mavenProperties(project: Element, baseDir: File): Map<String, String> {
        val properties = mutableMapOf(
            "basedir" to baseDir.path,
            "project.basedir" to baseDir.path
        )
        project.childNodes.elements().filter { it.tagName == "properties" }.forEach { element ->
            element.childNodes.elements().forEach { properties.putIfAbsent(it.tagName, it.textContent.trim()) }
        }
        return properties
    }

    /** Expands `${...}` references; returns `null` if a property cannot be resolved. */
    private fun expandMavenProperties(value: String, properties: Map<String, String>): String? {
        var result = value
        repeat(10) {
            val match = MAVEN_PROPERTY.find(result) ?: return result
            val replacement = properties[match.groupValues[1]] ?: return null
            result = result.replaceRange(match.range, replacement)
        }
        return if (MAVEN_PROPERTY.containsMatchIn(result)) null else result
    }

    private val MAVEN_PROPERTY = Regex("""\$\{([^}]+)}""")

    private fun parseXml(file: File): org.w3c.dom.Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isExpandEntityReferences = false
        // No DOCTYPE, no external entities (XXE): a pom.xml never needs them.
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        val builder = factory.newDocumentBuilder()
        builder.setErrorHandler(null)
        return builder.parse(file)
    }

    private fun org.w3c.dom.NodeList.elements(): List<Element> =
        (0 until length).mapNotNull { item(it) as? Element }

    private fun childText(element: Element, tag: String): String? =
        element.childNodes.elements().firstOrNull { it.tagName == tag }?.textContent?.trim()?.takeIf { it.isNotEmpty() }

    // ----------------------------------------------------------------------------------------------------- Gradle

    fun detectGradle(buildFile: File, rootDir: File? = null): BuildConfigDetection {
        val source = stripComments(buildFile.readText())
        val projectDir = buildFile.absoluteFile.parentFile
        val root = rootDir?.absoluteFile ?: projectDir

        fun unsupported(reason: String) = BuildConfigDetection.Unsupported(buildFile, reason)

        val spotlessBlocks = findBlocks(source, "spotless")
        val java = spotlessBlocks.firstNotNullOfOrNull { findBlocks(it, "java").firstOrNull() }
        if (java == null) {
            return if (spotlessBlocks.isEmpty() && source.contains("spotless")) {
                BuildConfigDetection.Unsupported(
                    buildFile, "Spotless is referenced, but no literal spotless { java { ... } } block was found", searchParent = true
                )
            } else {
                BuildConfigDetection.NotFound
            }
        }

        UNSUPPORTED_FORMATTERS.firstOrNull { findCalls(java, it).isNotEmpty() }?.let {
            return unsupported("the Java formatter $it() is not supported")
        }

        val eclipse = findCalls(java, "eclipse")
        val gjf = findCalls(java, "googleJavaFormat")
        val palantir = findCalls(java, "palantirJavaFormat")
        if (eclipse.size + gjf.size + palantir.size > 1) return unsupported("more than one Java formatter is configured")

        fun singlePath(method: String): Result<File?> {
            val calls = findCalls(java, method)
            if (calls.isEmpty()) return Result.success(null)
            val args = calls.singleOrNull()?.let(::splitArguments)?.singleOrNull()
                ?: return Result.failure(IllegalArgumentException("$method(...) must be called once with a single file"))
            val path = resolveGradlePath(args, projectDir, root)
                ?: return Result.failure(IllegalArgumentException("$method($args) is not a literal path"))
            return existingFile(projectDir, path.path)
        }

        var eclipseFile: File? = null
        val formatter = when {
            eclipse.isNotEmpty() -> {
                eclipseFile = singlePath("configFile").getOrElse { return unsupported(it.message!!) }
                SpotlessFormatSettings.FormatterType.ECLIPSE
            }
            gjf.isNotEmpty() -> {
                if (findCalls(java, "aosp").isNotEmpty() || Regex("""(?i)style\s*\(?\s*["']AOSP""").containsMatchIn(java)) {
                    return unsupported("Google Java Format style AOSP is not supported")
                }
                SpotlessFormatSettings.FormatterType.GOOGLE_JAVA_FORMAT
            }
            palantir.isNotEmpty() -> {
                if (Regex("""(?i)style\s*\(?\s*["'](GOOGLE|AOSP)""").containsMatchIn(java)) {
                    return unsupported("Palantir Java Format styles other than PALANTIR are not supported")
                }
                SpotlessFormatSettings.FormatterType.PALANTIR_JAVA_FORMAT
            }
            else -> null
        }

        val importOrderFile = singlePath("importOrderFile").getOrElse { return unsupported(it.message!!) }
        var importOrder: List<String>? = null
        if (importOrderFile == null) {
            val calls = findCalls(java, "importOrder")
            if (calls.size > 1) return unsupported("importOrder(...) is called more than once")
            calls.singleOrNull()?.let { args ->
                importOrder = splitArguments(args).map {
                    stringLiteral(it) ?: return unsupported("importOrder($args) must only contain string literals")
                }
            }
        }
        val removeUnusedImports = findCalls(java, "removeUnusedImports").isNotEmpty()
        val ignored = listOf("licenseHeader", "formatAnnotations", "toggleOffOn", "cleanthat")
            .filter { findCalls(java, it).isNotEmpty() }

        return finish(buildFile, formatter, eclipseFile, importOrderFile, importOrder, removeUnusedImports, ignored)
    }

    /** The Gradle root project directory: the closest directory (up to [boundary]) with a settings file. */
    private fun gradleRootDir(projectDir: File, boundary: File?): File {
        val boundaryPath = boundary?.toNormalizedPath()
        var next: File? = projectDir
        while (next != null) {
            val dir: File = next
            if (GRADLE_SETTINGS_FILE_NAMES.any { File(dir, it).isFile }) return dir
            val dirPath = dir.toNormalizedPath()
            if (boundaryPath == null || dirPath == boundaryPath || !dirPath.startsWith(boundaryPath)) break
            next = dir.parentFile
        }
        return boundary ?: projectDir
    }

    /** Resolves `"path"`, `file("path")`, `rootProject.file("path")`, `"$rootDir/path"` etc.; `null` otherwise. */
    internal fun resolveGradlePath(expression: String, projectDir: File, rootDir: File): File? {
        var expr = expression.trim()
        var base = projectDir
        FILE_CALL.matchEntire(expr)?.let { match ->
            if (match.groupValues[1].startsWith("rootProject")) base = rootDir
            expr = match.groupValues[3].trim()
        }
        val literal = stringLiteral(expr, interpolate = { name ->
            when (name) {
                "rootDir", "project.rootDir", "rootProject.rootDir", "rootProject.projectDir" -> rootDir.path
                "projectDir", "project.projectDir" -> projectDir.path
                else -> null
            }
        }) ?: return null
        val file = File(literal)
        return if (file.isAbsolute) file else File(base, literal)
    }

    private val FILE_CALL = Regex("""^((?:rootProject|project)\.)?(layout\.projectDirectory\.)?file\s*\((.*)\)$""", RegexOption.DOT_MATCHES_ALL)

    /**
     * Parses a Groovy/Kotlin string literal. `$name` / `${name}` templates are replaced via [interpolate]; `null` is
     * returned for anything that is not a plain literal or contains an unknown template.
     */
    internal fun stringLiteral(expression: String, interpolate: (String) -> String? = { null }): String? {
        val expr = expression.trim()
        if (expr.length < 2) return null
        val quote = expr.first()
        if ((quote != '"' && quote != '\'') || expr.last() != quote) return null
        val content = expr.substring(1, expr.length - 1)
        val result = StringBuilder()
        var i = 0
        while (i < content.length) {
            val c = content[i]
            when {
                c == quote -> return null
                c == '\\' && i + 1 < content.length -> {
                    result.append(content[i + 1]); i += 2; continue
                }
                c == '$' && quote == '"' -> {
                    val match = TEMPLATE.matchAt(content, i) ?: return null
                    val name = match.groupValues[1].ifEmpty { match.groupValues[2] }
                    result.append(interpolate(name) ?: return null)
                    i = match.range.last + 1
                    continue
                }
                else -> result.append(c)
            }
            i++
        }
        return result.toString()
    }

    private val TEMPLATE = Regex("""\$\{([\w.]+)}|\$([A-Za-z_]\w*)""")

    /** Bodies of all `name { ... }` blocks in [source] (not nested in each other). */
    internal fun findBlocks(source: String, name: String): List<String> {
        val result = mutableListOf<String>()
        val pattern = Regex("""(?<![\w.$])${Regex.escape(name)}\s*\{""")
        var from = 0
        while (true) {
            val match = pattern.find(source, from) ?: break
            if (isInsideString(source, match.range.first)) {
                from = match.range.last + 1
                continue
            }
            val open = match.range.last
            val close = findClosing(source, open, '{', '}')
            if (close < 0) break
            result += source.substring(open + 1, close)
            from = close + 1
        }
        return result
    }

    /**
     * Argument strings of all calls of [method] in [source], with or without parentheses (Groovy: `method 'a', 'b'`).
     * `eclipse()` returns `""`; chained calls such as `eclipse().configFile(...)` are found separately.
     */
    internal fun findCalls(source: String, method: String): List<String> {
        val result = mutableListOf<String>()
        val pattern = Regex("""(?<![\w$])${Regex.escape(method)}(?![\w$])""")
        for (match in pattern.findAll(source)) {
            if (isInsideString(source, match.range.first)) continue
            var i = match.range.last + 1
            while (i < source.length && (source[i] == ' ' || source[i] == '\t')) i++
            if (i < source.length && source[i] == '(') {
                val close = findClosing(source, i, '(', ')')
                if (close < 0) continue
                result += source.substring(i + 1, close).trim()
            } else if (i < source.length && (source[i] == '"' || source[i] == '\'' || source[i].isLetter())) {
                // Groovy command expression: the arguments run until the end of the line.
                var end = i
                while (end < source.length && source[end] != '\n' && source[end] != ';' && source[end] != '}') end++
                result += source.substring(i, end).trim()
            }
        }
        return result
    }

    /** Splits a comma-separated argument list on the top level (outside strings, parentheses and brackets). */
    internal fun splitArguments(arguments: String): List<String> {
        if (arguments.isBlank()) return emptyList()
        val result = mutableListOf<String>()
        var depth = 0
        var start = 0
        var i = 0
        while (i < arguments.length) {
            val c = arguments[i]
            when (c) {
                '"', '\'' -> i = skipString(arguments, i) - 1
                '(', '[', '{' -> depth++
                ')', ']', '}' -> depth--
                ',' -> if (depth == 0) {
                    result += arguments.substring(start, i).trim()
                    start = i + 1
                }
            }
            i++
        }
        result += arguments.substring(start).trim()
        return result
    }

    /** Index of the bracket closing the one at [open], skipping strings; -1 if unbalanced. */
    private fun findClosing(source: String, open: Int, openChar: Char, closeChar: Char): Int {
        var depth = 0
        var i = open
        while (i < source.length) {
            when (source[i]) {
                '"', '\'' -> { i = skipString(source, i); continue }
                openChar -> depth++
                closeChar -> if (--depth == 0) return i
            }
            i++
        }
        return -1
    }

    /** Returns the index after the string literal starting at [start] (handles `"""` and escapes). */
    private fun skipString(source: String, start: Int): Int {
        val quote = source[start]
        if (source.startsWith("$quote$quote$quote", start)) {
            val end = source.indexOf("$quote$quote$quote", start + 3)
            return if (end < 0) source.length else end + 3
        }
        var i = start + 1
        while (i < source.length) {
            when (source[i]) {
                '\\' -> i++
                quote -> return i + 1
                '\n' -> return i
            }
            i++
        }
        return source.length
    }

    private fun isInsideString(source: String, index: Int): Boolean {
        var i = 0
        while (i < index) {
            if (source[i] == '"' || source[i] == '\'') {
                val end = skipString(source, i)
                if (index < end) return true
                i = end
            } else {
                i++
            }
        }
        return false
    }

    /** Removes `//` and `/* */` comments outside of string literals. */
    internal fun stripComments(source: String): String {
        val result = StringBuilder(source.length)
        var i = 0
        while (i < source.length) {
            val c = source[i]
            when {
                c == '"' || c == '\'' -> {
                    val end = skipString(source, i)
                    result.append(source, i, end)
                    i = end
                }
                source.startsWith("//", i) -> {
                    while (i < source.length && source[i] != '\n') i++
                }
                source.startsWith("/*", i) -> {
                    val end = source.indexOf("*/", i + 2)
                    i = if (end < 0) source.length else end + 2
                    result.append(' ')
                }
                else -> {
                    result.append(c)
                    i++
                }
            }
        }
        return result.toString()
    }

    // ----------------------------------------------------------------------------------------------------- common

    private fun finish(
        buildFile: File,
        formatter: SpotlessFormatSettings.FormatterType?,
        eclipseFile: File?,
        importOrderFile: File?,
        importOrder: List<String>?,
        removeUnusedImports: Boolean,
        ignored: List<String>
    ): BuildConfigDetection {
        if (formatter == null) {
            return BuildConfigDetection.Unsupported(
                buildFile, "no supported Java formatter (eclipse, googleJavaFormat or palantirJavaFormat) is configured"
            )
        }
        val ignoredSteps = ignored.toMutableList()
        if (formatter == SpotlessFormatSettings.FormatterType.ECLIPSE && removeUnusedImports) {
            ignoredSteps += "removeUnusedImports"
        }
        if (formatter != SpotlessFormatSettings.FormatterType.ECLIPSE &&
            (importOrderFile != null || importOrder != null)
        ) {
            ignoredSteps += "importOrder"
        }
        return BuildConfigDetection.Detected(
            BuildJavaConfig(
                buildFile = buildFile.absoluteFile,
                formatter = formatter,
                eclipseConfigFile = eclipseFile,
                importOrderFile = importOrderFile,
                importOrder = importOrder,
                removeUnusedImports = removeUnusedImports,
                ignoredSteps = ignoredSteps
            )
        )
    }

    private fun existingFile(baseDir: File, path: String): Result<File?> {
        val file = File(path).let { if (it.isAbsolute) it else File(baseDir, path) }.normalize().absoluteFile
        return if (file.isFile) Result.success(file) else Result.failure(IllegalArgumentException("file not found: ${file.path}"))
    }

    private fun File.toNormalizedPath(): Path = toPath().toAbsolutePath().normalize()
}
