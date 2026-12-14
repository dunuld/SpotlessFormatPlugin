package de.spotlessformatplugin.services

import de.spotlessformatplugin.services.formatters.EclipseFormatter
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import de.spotlessformatplugin.settings.SpotlessFormatSettings.FormatterType
import junit.framework.TestCase
import java.io.File
import java.nio.file.Files

class BuildConfigExporterTest : TestCase() {

    private lateinit var root: File

    override fun setUp() {
        super.setUp()
        root = Files.createTempDirectory("buildConfigExportTest").toFile().canonicalFile
    }

    override fun tearDown() {
        try {
            root.deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    private fun write(path: String, content: String = ""): File =
        File(root, path).also {
            it.parentFile.mkdirs()
            it.writeText(content)
        }

    private fun profilesXml(vararg names: String): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>\n<profiles version=\"23\">\n")
        names.forEachIndexed { index, name ->
            append("    <profile kind=\"CodeFormatterProfile\" name=\"$name\" version=\"23\">\n")
            append("        <setting id=\"org.eclipse.jdt.core.formatter.tabulation.size\" value=\"${index + 2}\"/>\n")
            append("    </profile>\n")
        }
        append("</profiles>\n")
    }

    private fun eclipseSettings(): ExportSettings = ExportSettings(
        formatter = FormatterType.ECLIPSE,
        eclipseConfigFile = write("config/eclipse.xml", profilesXml("Team")),
        eclipseProfiles = listOf("Team"),
        eclipseProfile = "Team",
        importOrderFile = write("config/java.importorder", "0=java\n1=javax\n")
    )

    private fun gjfSettings(fixImports: Boolean = true) = ExportSettings(
        formatter = FormatterType.GOOGLE_JAVA_FORMAT,
        removeUnusedImports = fixImports,
        googleJavaFormatVersion = "1.28.0"
    )

    private fun inserted(result: InsertResult): InsertResult.Inserted {
        assertTrue("expected an insertion but was $result", result is InsertResult.Inserted)
        return result as InsertResult.Inserted
    }

    private fun detected(buildFile: File): BuildJavaConfig {
        val result = BuildConfigDetector.detectInBuildFile(buildFile, root)
        assertTrue("expected a detected configuration but was $result", result is BuildConfigDetection.Detected)
        return (result as BuildConfigDetection.Detected).config
    }

    // ------------------------------------------------------------------------------------------------ generation

    fun testGradleKotlinEclipse() {
        val snippet = BuildConfigExporter.generate(BuildTarget.GRADLE_KOTLIN, eclipseSettings(), root)
        assertEquals(
            """
            plugins {
                id("com.diffplug.spotless") version "${BuildConfigExporter.SPOTLESS_GRADLE_PLUGIN_VERSION}"
            }

            spotless {
                java {
                    eclipse().configFile("config/eclipse.xml")
                    importOrderFile("config/java.importorder")
                    trimTrailingWhitespace()
                    endWithNewline()
                }
            }
            """.trimIndent(),
            snippet
        )
    }

    fun testGradleGroovyGoogleJavaFormatWithRatchet() {
        val snippet = BuildConfigExporter.generate(
            BuildTarget.GRADLE_GROOVY, gjfSettings(), root, ExportOptions(ratchetFrom = "origin/main")
        )
        assertEquals(
            """
            plugins {
                id 'com.diffplug.spotless' version '${BuildConfigExporter.SPOTLESS_GRADLE_PLUGIN_VERSION}'
            }

            spotless {
                ratchetFrom('origin/main')

                java {
                    removeUnusedImports()
                    googleJavaFormat('1.28.0').reorderImports(true)
                    trimTrailingWhitespace()
                    endWithNewline()
                }
            }
            """.trimIndent(),
            snippet
        )
    }

    fun testGradleKotlinGoogleJavaFormatWithoutFixImports() {
        val snippet = BuildConfigExporter.generate(
            BuildTarget.GRADLE_KOTLIN, gjfSettings(fixImports = false).copy(googleJavaFormatVersion = null), root,
            ExportOptions(ratchetFrom = "origin/develop")
        )
        assertTrue(snippet, snippet.contains("    ratchetFrom(\"origin/develop\")\n"))
        assertTrue(snippet, snippet.contains("        googleJavaFormat()\n"))
        assertFalse(snippet, snippet.contains("removeUnusedImports"))
        assertFalse(snippet, snippet.contains("reorderImports"))
    }

    fun testMavenEclipseWithRatchet() {
        val snippet = BuildConfigExporter.generate(
            BuildTarget.MAVEN, eclipseSettings(), root, ExportOptions(ratchetFrom = "origin/main")
        )
        assertEquals(
            """
            <plugin>
              <groupId>com.diffplug.spotless</groupId>
              <artifactId>spotless-maven-plugin</artifactId>
              <version>${BuildConfigExporter.SPOTLESS_MAVEN_PLUGIN_VERSION}</version>
              <configuration>
                <ratchetFrom>origin/main</ratchetFrom>
                <java>
                  <eclipse>
                    <file>config/eclipse.xml</file>
                  </eclipse>
                  <importOrder>
                    <file>config/java.importorder</file>
                  </importOrder>
                  <trimTrailingWhitespace/>
                  <endWithNewline/>
                </java>
              </configuration>
            </plugin>
            """.trimIndent(),
            snippet
        )
    }

    fun testMavenGoogleJavaFormat() {
        val snippet = BuildConfigExporter.generate(BuildTarget.MAVEN, gjfSettings(), root)
        assertFalse(snippet, snippet.contains("ratchetFrom"))
        assertTrue(
            snippet, snippet.contains(
                """
                |      <removeUnusedImports/>
                |      <googleJavaFormat>
                |        <version>1.28.0</version>
                |        <reorderImports>true</reorderImports>
                |      </googleJavaFormat>
                """.trimMargin()
            )
        )
        val plain = BuildConfigExporter.generate(BuildTarget.MAVEN, gjfSettings(fixImports = false).copy(googleJavaFormatVersion = null), root)
        assertTrue(plain, plain.contains("      <googleJavaFormat/>\n"))
        assertFalse(plain, plain.contains("removeUnusedImports"))
    }

    fun testGenericStepsOnly() {
        val settings = ExportSettings(formatter = null, importOrderFile = write("java.importorder", "0=java\n"))
        val gradle = BuildConfigExporter.generate(BuildTarget.GRADLE_KOTLIN, settings, root)
        assertTrue(gradle, gradle.contains("    java {\n        importOrderFile(\"java.importorder\")\n        trimTrailingWhitespace()\n"))
        assertFalse(gradle, gradle.contains("eclipse"))
        val maven = BuildConfigExporter.generate(BuildTarget.MAVEN, settings, root)
        assertTrue(maven, maven.contains("<importOrder>"))
        assertFalse(maven, maven.contains("<eclipse"))
    }

    fun testEclipseWithoutConfigFile() {
        val settings = ExportSettings(formatter = FormatterType.ECLIPSE)
        assertTrue(settings.eclipseWithoutConfigFile)
        assertTrue(BuildConfigExporter.generate(BuildTarget.GRADLE_GROOVY, settings, root).contains("        eclipse()\n"))
        assertTrue(BuildConfigExporter.generate(BuildTarget.MAVEN, settings, root).contains("      <eclipse/>\n"))
    }

    fun testPathsAreRelativeToTheBuildFileDirectory() {
        val xml = write("shared/format\$it's.xml", profilesXml("Team"))
        val settings = ExportSettings(formatter = FormatterType.ECLIPSE, eclipseConfigFile = xml)
        val moduleDir = File(root, "app").also { it.mkdirs() }

        assertEquals("../shared/format\$it's.xml", BuildConfigExporter.relativePath(xml, moduleDir))
        assertEquals("shared/format\$it's.xml", BuildConfigExporter.relativePath(xml, root))
        assertTrue(
            BuildConfigExporter.generate(BuildTarget.GRADLE_KOTLIN, settings, moduleDir)
                .contains("eclipse().configFile(\"../shared/format\\\$it's.xml\")")
        )
        assertTrue(
            BuildConfigExporter.generate(BuildTarget.GRADLE_GROOVY, settings, moduleDir)
                .contains("eclipse().configFile('../shared/format\$it\\'s.xml')")
        )
        assertTrue(
            BuildConfigExporter.generate(BuildTarget.MAVEN, settings, moduleDir)
                .contains("<file>../shared/format\$it's.xml</file>")
        )
    }

    fun testXmlSpecialCharactersAreEscaped() {
        val xml = write("a&b/eclipse.xml", profilesXml("Team"))
        val snippet = BuildConfigExporter.generate(
            BuildTarget.MAVEN, ExportSettings(FormatterType.ECLIPSE, eclipseConfigFile = xml), root,
            ExportOptions(ratchetFrom = "origin/a<b")
        )
        assertTrue(snippet, snippet.contains("<file>a&amp;b/eclipse.xml</file>"))
        assertTrue(snippet, snippet.contains("<ratchetFrom>origin/a&lt;b</ratchetFrom>"))
    }

    fun testMultipleProfilesAddANote() {
        val xml = write("eclipse.xml", profilesXml("First", "Second"))
        val settings = ExportSettings(
            FormatterType.ECLIPSE, eclipseConfigFile = xml, eclipseProfiles = listOf("First", "Second"), eclipseProfile = "Second"
        )
        assertTrue(settings.hasMultipleProfiles)
        val gradle = BuildConfigExporter.generate(BuildTarget.GRADLE_KOTLIN, settings, root)
        assertTrue(gradle, gradle.contains("        // Spotless requires a formatter XML with a single profile"))
        assertTrue(gradle, gradle.contains("uses the profile \"Second\"."))
        val maven = BuildConfigExporter.generate(BuildTarget.MAVEN, settings, root)
        assertTrue(maven, maven.contains("      <!-- Spotless requires a formatter XML with a single profile"))

        val copy = File(root, BuildConfigExporter.singleProfileFileName(xml, "Second"))
        val single = settings.withSingleProfileFile(copy)
        assertFalse(single.hasMultipleProfiles)
        assertFalse(BuildConfigExporter.generate(BuildTarget.GRADLE_KOTLIN, single, root).contains("//"))
        assertTrue(BuildConfigExporter.generate(BuildTarget.GRADLE_KOTLIN, single, root).contains("eclipse().configFile(\"eclipse-Second.xml\")"))
    }

    // -------------------------------------------------------------------------------------------------- settings

    fun testSettingsFromEclipseState() {
        write("config/eclipse.xml", profilesXml("First", "Second"))
        write("config/java.importorder", "0=java\n")
        val state = SpotlessFormatSettings.State().apply {
            formatterType = FormatterType.ECLIPSE
            formatterXmlPath = "config/eclipse.xml"
            formatterProfile = "Second"
            importOrderPath = "${SpotlessPaths.PROJECT_DIR_MACRO}/config/java.importorder"
        }
        val settings = BuildConfigExporter.settingsFrom(state, root.path)
        assertEquals(FormatterType.ECLIPSE, settings.formatter)
        assertEquals(File(root, "config/eclipse.xml"), settings.eclipseConfigFile)
        assertEquals(listOf("First", "Second"), settings.eclipseProfiles)
        assertEquals("Second", settings.eclipseProfile)
        assertEquals(File(root, "config/java.importorder"), settings.importOrderFile)
        assertTrue(settings.missingFiles.isEmpty())

        state.formatterProfile = ""
        assertEquals("First", BuildConfigExporter.settingsFrom(state, root.path).eclipseProfile)
    }

    fun testSettingsFromReportsMissingFiles() {
        val state = SpotlessFormatSettings.State().apply {
            formatterType = FormatterType.ECLIPSE
            formatterXmlPath = "missing.xml"
        }
        val settings = BuildConfigExporter.settingsFrom(state, root.path)
        assertNull(settings.eclipseConfigFile)
        assertEquals(listOf("missing.xml"), settings.missingFiles)
        assertTrue(settings.eclipseWithoutConfigFile)
    }

    fun testSettingsFromGoogleJavaFormatAndGenericMode() {
        val gjf = SpotlessFormatSettings.State().apply {
            formatterType = FormatterType.GOOGLE_JAVA_FORMAT
            gjfFixImports = false
        }
        val settings = BuildConfigExporter.settingsFrom(gjf, root.path, googleJavaFormatVersion = "1.28.0")
        assertEquals(FormatterType.GOOGLE_JAVA_FORMAT, settings.formatter)
        assertFalse(settings.removeUnusedImports)
        assertEquals("1.28.0", settings.googleJavaFormatVersion)
        assertNull(BuildConfigExporter.settingsFrom(gjf, root.path, googleJavaFormatVersion = "unknown").googleJavaFormatVersion)

        write("java.importorder", "0=java\n")
        val generic = SpotlessFormatSettings.State().apply {
            configurationMode = SpotlessFormatSettings.ConfigurationMode.SPOTLESS
            spotlessConfigPath = "java.importorder"
        }
        val genericSettings = BuildConfigExporter.settingsFrom(generic, root.path)
        assertNull(genericSettings.formatter)
        assertEquals(File(root, "java.importorder"), genericSettings.importOrderFile)
    }

    private fun palantirSettings(fixImports: Boolean = true) = ExportSettings(
        formatter = FormatterType.PALANTIR_JAVA_FORMAT,
        removeUnusedImports = fixImports,
        palantirJavaFormatVersion = "2.103.0"
    )

    fun testGradlePalantirJavaFormatWithLicenseHeader() {
        val header = write("config/license.txt", "/* (C) \$YEAR */\n")
        val kotlin = BuildConfigExporter.generate(BuildTarget.GRADLE_KOTLIN, palantirSettings().copy(licenseHeaderFile = header), root)
        assertTrue(kotlin, kotlin.contains("        palantirJavaFormat(\"2.103.0\")\n        licenseHeaderFile(\"config/license.txt\")\n"))
        assertFalse(kotlin, kotlin.contains("//"))

        val groovy = BuildConfigExporter.generate(BuildTarget.GRADLE_GROOVY, palantirSettings().copy(palantirJavaFormatVersion = null), root)
        assertTrue(groovy, groovy.contains("        palantirJavaFormat()\n"))
        assertFalse(groovy, groovy.contains("licenseHeaderFile"))
    }

    fun testMavenPalantirJavaFormatWithLicenseHeader() {
        val header = write("config/license.txt", "/* (C) \$YEAR */\n")
        val snippet = BuildConfigExporter.generate(BuildTarget.MAVEN, palantirSettings().copy(licenseHeaderFile = header), root)
        assertTrue(
            snippet, snippet.contains(
                """
                |      <palantirJavaFormat>
                |        <version>2.103.0</version>
                |      </palantirJavaFormat>
                |      <licenseHeader>
                |        <file>config/license.txt</file>
                |      </licenseHeader>
                |      <trimTrailingWhitespace/>
                """.trimMargin()
            )
        )
    }

    fun testPalantirWithoutFixImportsAddsANote() {
        for (target in BuildTarget.entries) {
            val snippet = BuildConfigExporter.generate(target, palantirSettings(fixImports = false), root)
            assertTrue(snippet, snippet.contains("always sorts imports and removes unused imports"))
        }
    }

    fun testSettingsFromPalantirAndLicenseHeader() {
        write("license.txt", "/* header */\n")
        val state = SpotlessFormatSettings.State().apply {
            formatterType = FormatterType.PALANTIR_JAVA_FORMAT
            palantirFixImports = false
            licenseHeaderPath = "license.txt"
        }
        val settings = BuildConfigExporter.settingsFrom(state, root.path, palantirJavaFormatVersion = "2.103.0")
        assertEquals(FormatterType.PALANTIR_JAVA_FORMAT, settings.formatter)
        assertFalse(settings.removeUnusedImports)
        assertEquals("2.103.0", settings.palantirJavaFormatVersion)
        assertEquals(File(root, "license.txt"), settings.licenseHeaderFile)
        assertNull(BuildConfigExporter.settingsFrom(state, root.path, palantirJavaFormatVersion = "unknown").palantirJavaFormatVersion)

        // The license header is exported in every mode; a missing file is reported.
        val generic = SpotlessFormatSettings.State().apply {
            configurationMode = SpotlessFormatSettings.ConfigurationMode.SPOTLESS
            licenseHeaderPath = "missing-license.txt"
        }
        val genericSettings = BuildConfigExporter.settingsFrom(generic, root.path)
        assertNull(genericSettings.licenseHeaderFile)
        assertEquals(listOf("missing-license.txt"), genericSettings.missingFiles)
    }

    fun testPalantirRoundTripThroughBuildConfigDetector() {
        for (target in BuildTarget.entries) {
            val dir = File(root, "palantir-${target.name}").also { it.mkdirs() }
            val initial = if (target == BuildTarget.MAVEN) "<project>\n</project>\n" else ""
            val text = inserted(BuildConfigExporter.insert(target, initial, palantirSettings(), dir)).text
            val config = detected(File(dir, target.fileName).also { it.writeText(text) })
            assertEquals(FormatterType.PALANTIR_JAVA_FORMAT, config.formatter)
            assertEquals("$target: ${config.ignoredSteps}", emptyList<String>(), config.ignoredSteps)

            val again = BuildConfigExporter.settingsFrom(config.applyTo(SpotlessFormatSettings.State()), root.path)
            assertEquals(FormatterType.PALANTIR_JAVA_FORMAT, again.formatter)
            assertTrue(again.removeUnusedImports)
        }
    }

    // ------------------------------------------------------------------------------------------------ round trip

    private fun roundTrip(target: BuildTarget, settings: ExportSettings, options: ExportOptions = ExportOptions()) {
        val dir = File(root, "rt-${target.name}-${options.ratchetFrom != null}").also { it.mkdirs() }
        val initial = if (target == BuildTarget.MAVEN) "<project>\n</project>\n" else ""
        val text = inserted(BuildConfigExporter.insert(target, initial, settings, dir, options)).text
        val buildFile = File(dir, target.fileName).also { it.writeText(text) }

        val config = detected(buildFile)
        assertEquals(settings.formatter, config.formatter)
        assertEquals(settings.eclipseConfigFile, config.eclipseConfigFile)
        assertEquals(settings.importOrderFile, config.importOrderFile)
        assertNull(config.importOrder)
        assertEquals(settings.removeUnusedImports, config.removeUnusedImports)
        assertEquals("$target: ${config.ignoredSteps}", emptyList<String>(), config.ignoredSteps)

        val state = config.applyTo(SpotlessFormatSettings.State())
        val again = BuildConfigExporter.settingsFrom(state, root.path, settings.googleJavaFormatVersion)
        assertEquals(settings.formatter, again.formatter)
        assertEquals(settings.eclipseConfigFile, again.eclipseConfigFile)
        assertEquals(settings.importOrderFile, again.importOrderFile)
        assertEquals(settings.removeUnusedImports, again.removeUnusedImports)
    }

    fun testRoundTripThroughBuildConfigDetector() {
        for (target in BuildTarget.entries) {
            for (options in listOf(ExportOptions(), ExportOptions(ratchetFrom = "origin/main"))) {
                roundTrip(target, eclipseSettings(), options)
                roundTrip(target, eclipseSettings().copy(importOrderFile = null), options)
                roundTrip(target, gjfSettings(fixImports = true), options)
                roundTrip(target, gjfSettings(fixImports = false), options)
            }
        }
    }

    fun testRoundTripWithPathsOutsideTheBuildDirectory() {
        val settings = eclipseSettings()
        for (target in BuildTarget.entries) {
            val dir = File(root, "modules/${target.name}").also { it.mkdirs() }
            val initial = if (target == BuildTarget.MAVEN) "<project>\n</project>\n" else ""
            val text = inserted(BuildConfigExporter.insert(target, initial, settings, dir)).text
            assertTrue(text, text.contains("../../config/eclipse.xml"))
            val config = detected(File(dir, target.fileName).also { it.writeText(text) })
            assertEquals(settings.eclipseConfigFile, config.eclipseConfigFile)
            assertEquals(settings.importOrderFile, config.importOrderFile)
        }
    }

    // ------------------------------------------------------------------------------------------------- insertion

    fun testInsertIntoGradleKotlinBuild() {
        val build = """
            import org.jetbrains.kotlin.gradle.dsl.JvmTarget

            plugins {
                java
                id("org.springframework.boot") version "3.5.0" // comment with }
            }

            dependencies {
                implementation("org.example:lib:1.0")
            }
        """.trimIndent() + "\n"
        val result = inserted(BuildConfigExporter.insert(BuildTarget.GRADLE_KOTLIN, build, gjfSettings(fixImports = false), root))
        assertTrue(result.pluginAdded)
        assertEquals(
            """
            import org.jetbrains.kotlin.gradle.dsl.JvmTarget

            plugins {
                java
                id("org.springframework.boot") version "3.5.0" // comment with }
                id("com.diffplug.spotless") version "${BuildConfigExporter.SPOTLESS_GRADLE_PLUGIN_VERSION}"
            }

            dependencies {
                implementation("org.example:lib:1.0")
            }

            spotless {
                java {
                    googleJavaFormat("1.28.0")
                    trimTrailingWhitespace()
                    endWithNewline()
                }
            }
            """.trimIndent() + "\n",
            result.text
        )
        assertEquals(result.text, BuildConfigExporter.applyEdits(build, result.edits))
    }

    fun testInsertIntoGradleGroovyBuildWithTabsAndSingleLinePluginsBlock() {
        val build = "plugins { id 'java' }\n\nrepositories {\n\tmavenCentral()\n}"
        val result = inserted(
            BuildConfigExporter.insert(BuildTarget.GRADLE_GROOVY, build, gjfSettings(fixImports = false), root, ExportOptions("origin/main"))
        )
        assertTrue(result.pluginAdded)
        assertEquals(
            "plugins { id 'java'\n" +
                    "\tid 'com.diffplug.spotless' version '${BuildConfigExporter.SPOTLESS_GRADLE_PLUGIN_VERSION}'\n" +
                    "}\n\nrepositories {\n\tmavenCentral()\n}\n\n" +
                    "spotless {\n\tratchetFrom('origin/main')\n\n\tjava {\n\t\tgoogleJavaFormat('1.28.0')\n" +
                    "\t\ttrimTrailingWhitespace()\n\t\tendWithNewline()\n\t}\n}\n",
            result.text
        )
    }

    fun testInsertIntoGradleBuildWithoutPluginsBlock() {
        val build = "apply plugin: 'java'\n// plugins { }\n"
        val result = inserted(BuildConfigExporter.insert(BuildTarget.GRADLE_GROOVY, build, eclipseSettings(), root))
        assertFalse(result.pluginAdded)
        assertTrue(result.text, result.text.startsWith(build + "\nspotless {\n"))
    }

    fun testInsertIgnoresNestedPluginsBlocks() {
        val build = "buildscript {\n    plugins {\n    }\n}\n"
        val result = inserted(BuildConfigExporter.insert(BuildTarget.GRADLE_KOTLIN, build, eclipseSettings(), root))
        assertFalse(result.pluginAdded)
    }

    fun testGradleBuildWithSpotlessIsNotModified() {
        val build = "plugins {\n    id(\"com.diffplug.spotless\") version \"7.0.0\"\n}\n"
        assertEquals(InsertResult.AlreadyConfigured, BuildConfigExporter.insert(BuildTarget.GRADLE_KOTLIN, build, eclipseSettings(), root))
        assertEquals(
            InsertResult.AlreadyConfigured,
            BuildConfigExporter.insert(BuildTarget.GRADLE_GROOVY, "spotless {\n  java { }\n}\n", eclipseSettings(), root)
        )
    }

    fun testInsertIntoMavenBuildWithPlugins() {
        val pom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <!-- <build><plugins></plugins></build> -->
                <build>
                    <pluginManagement>
                        <plugins>
                            <plugin><artifactId>maven-surefire-plugin</artifactId></plugin>
                        </plugins>
                    </pluginManagement>
                    <plugins>
                        <plugin>
                            <artifactId>maven-compiler-plugin</artifactId>
                        </plugin>
                    </plugins>
                </build>
                <profiles>
                    <profile>
                        <build><plugins></plugins></build>
                    </profile>
                </profiles>
            </project>
        """.trimIndent() + "\n"
        val result = inserted(BuildConfigExporter.insert(BuildTarget.MAVEN, pom, gjfSettings(fixImports = false), root))
        val expected = pom.replace(
            "            </plugin>\n        </plugins>\n    </build>",
            """
            |            </plugin>
            |            <plugin>
            |                <groupId>com.diffplug.spotless</groupId>
            |                <artifactId>spotless-maven-plugin</artifactId>
            |                <version>${BuildConfigExporter.SPOTLESS_MAVEN_PLUGIN_VERSION}</version>
            |                <configuration>
            |                    <java>
            |                        <googleJavaFormat>
            |                            <version>1.28.0</version>
            |                        </googleJavaFormat>
            |                        <trimTrailingWhitespace/>
            |                        <endWithNewline/>
            |                    </java>
            |                </configuration>
            |            </plugin>
            |        </plugins>
            |    </build>
            """.trimMargin()
        )
        assertFalse(expected == pom)
        assertEquals(expected, result.text)
    }

    fun testInsertIntoMavenBuildWithoutPlugins() {
        val pom = "<project>\n  <build>\n    <finalName>app</finalName>\n  </build>\n</project>\n"
        val result = inserted(BuildConfigExporter.insert(BuildTarget.MAVEN, pom, gjfSettings(fixImports = false), root))
        assertTrue(
            result.text, result.text.startsWith(
                "<project>\n  <build>\n    <finalName>app</finalName>\n    <plugins>\n      <plugin>\n" +
                        "        <groupId>com.diffplug.spotless</groupId>\n"
            )
        )
        assertTrue(result.text, result.text.endsWith("      </plugin>\n    </plugins>\n  </build>\n</project>\n"))
    }

    fun testInsertIntoMavenBuildWithoutBuild() {
        val pom = "<project>\n\t<modelVersion>4.0.0</modelVersion></project>"
        val result = inserted(BuildConfigExporter.insert(BuildTarget.MAVEN, pom, gjfSettings(fixImports = false), root))
        assertTrue(
            result.text, result.text.startsWith(
                "<project>\n\t<modelVersion>4.0.0</modelVersion>\n\t<build>\n\t\t<plugins>\n\t\t\t<plugin>\n"
            )
        )
        assertTrue(result.text, result.text.endsWith("\t\t\t</plugin>\n\t\t</plugins>\n\t</build>\n</project>"))
    }

    fun testMavenBuildWithSpotlessIsNotModified() {
        val pom = "<project><build><plugins><plugin><artifactId>spotless-maven-plugin</artifactId></plugin></plugins></build></project>"
        assertEquals(InsertResult.AlreadyConfigured, BuildConfigExporter.insert(BuildTarget.MAVEN, pom, eclipseSettings(), root))
    }

    fun testMalformedMavenBuild() {
        assertTrue(BuildConfigExporter.insert(BuildTarget.MAVEN, "<project><build></project>", eclipseSettings(), root) is InsertResult.Failed)
        assertTrue(BuildConfigExporter.insert(BuildTarget.MAVEN, "<settings></settings>", eclipseSettings(), root) is InsertResult.Failed)
    }

    // --------------------------------------------------------------------------------------- single-profile copy

    fun testSingleProfileXml() {
        val xml = write("eclipse.xml", profilesXml("First", "Second", "Third"))
        val copy = write(BuildConfigExporter.singleProfileFileName(xml, "Second"), BuildConfigExporter.singleProfileXml(xml, "Second"))
        assertEquals("eclipse-Second.xml", copy.name)
        assertEquals(listOf("Second"), EclipseFormatter.getProfileNames(copy))
        assertEquals(EclipseFormatter.parseEclipseSettings(xml, "Second"), EclipseFormatter.parseEclipseSettings(copy))
        assertTrue(copy.readText().startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>\n<profiles"))

        assertEquals("eclipse-My_Team_Profile.xml", BuildConfigExporter.singleProfileFileName(xml, "My Team/Profile"))
        try {
            BuildConfigExporter.singleProfileXml(xml, "Missing")
            fail("expected an exception")
        } catch (_: IllegalArgumentException) {
        }
    }
}
