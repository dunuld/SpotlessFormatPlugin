package de.spotlessformatplugin.services

import de.spotlessformatplugin.settings.SpotlessFormatSettings
import de.spotlessformatplugin.settings.SpotlessFormatSettings.FormatterType
import junit.framework.TestCase
import java.io.File
import java.nio.file.Files

class BuildConfigDetectorTest : TestCase() {

    private lateinit var root: File

    override fun setUp() {
        super.setUp()
        root = Files.createTempDirectory("buildConfigTest").toFile().canonicalFile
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
            it.writeText(content.trimIndent())
        }

    private fun detected(result: BuildConfigDetection): BuildJavaConfig {
        assertTrue("expected a detected configuration but was $result", result is BuildConfigDetection.Detected)
        return (result as BuildConfigDetection.Detected).config
    }

    private fun unsupported(result: BuildConfigDetection): String {
        assertTrue("expected an unsupported configuration but was $result", result is BuildConfigDetection.Unsupported)
        return (result as BuildConfigDetection.Unsupported).reason
    }

    // ------------------------------------------------------------------------------------------------------ Maven

    fun testMavenEclipseWithImportOrderFile() {
        val xml = write("config/eclipse.xml", "<profiles/>")
        val importOrder = write("config/java.importorder", "0=java\n")
        write(
            "pom.xml", """
            <project>
              <properties><spotless.config>config</spotless.config></properties>
              <build>
                <plugins>
                  <plugin>
                    <groupId>com.diffplug.spotless</groupId>
                    <artifactId>spotless-maven-plugin</artifactId>
                    <configuration>
                      <java>
                        <includes><include>src/**/*.java</include></includes>
                        <eclipse>
                          <file>${'$'}{project.basedir}/config/eclipse.xml</file>
                          <version>4.26</version>
                        </eclipse>
                        <importOrder><file>${'$'}{spotless.config}/java.importorder</file></importOrder>
                        <removeUnusedImports/>
                        <licenseHeader><file>header.txt</file></licenseHeader>
                      </java>
                    </configuration>
                  </plugin>
                </plugins>
              </build>
            </project>
            """
        )

        val config = detected(BuildConfigDetector.detect(root, root))
        assertEquals(FormatterType.ECLIPSE, config.formatter)
        assertEquals(xml, config.eclipseConfigFile)
        assertEquals(importOrder, config.importOrderFile)
        assertNull(config.importOrder)
        assertTrue(config.removeUnusedImports)
        assertEquals(listOf("includes", "licenseHeader", "removeUnusedImports"), config.ignoredSteps)
    }

    fun testMavenGoogleJavaFormatWithInlineOrder() {
        write(
            "pom.xml", """
            <project>
              <build><pluginManagement><plugins><plugin>
                <artifactId>spotless-maven-plugin</artifactId>
                <configuration><java>
                  <googleJavaFormat><version>1.17.0</version><style>GOOGLE</style></googleJavaFormat>
                  <importOrder><order>java,javax, org,com,</order></importOrder>
                  <removeUnusedImports/>
                </java></configuration>
              </plugin></plugins></pluginManagement></build>
            </project>
            """
        )

        val config = detected(BuildConfigDetector.detect(root, root))
        assertEquals(FormatterType.GOOGLE_JAVA_FORMAT, config.formatter)
        assertEquals(listOf("java", "javax", "org", "com"), config.importOrder)
        assertTrue(config.removeUnusedImports)
        assertEquals(listOf("importOrder"), config.ignoredSteps)
    }

    fun testMavenEclipseWithoutFileUsesDefaults() {
        write("pom.xml", mavenJava("<eclipse/>"))
        val config = detected(BuildConfigDetector.detect(root, root))
        assertEquals(FormatterType.ECLIPSE, config.formatter)
        assertNull(config.eclipseConfigFile)
    }

    fun testMavenMissingFileIsUnsupported() {
        write("pom.xml", mavenJava("<eclipse><file>missing.xml</file></eclipse>"))
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("file not found"))
    }

    fun testMavenUnknownPropertyIsUnsupported() {
        write("pom.xml", mavenJava("<eclipse><file>\${unknown}/eclipse.xml</file></eclipse>"))
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("unresolved property"))
    }

    fun testMavenUnsupportedFormatterAndStyle() {
        write("pom.xml", mavenJava("<prettier/>"))
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("prettier"))

        write("pom.xml", mavenJava("<palantirJavaFormat><style>GOOGLE</style></palantirJavaFormat>"))
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("GOOGLE"))

        write("pom.xml", mavenJava("<googleJavaFormat><style>AOSP</style></googleJavaFormat>"))
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("AOSP"))
    }

    fun testMavenDoctypeIsRejected() {
        write(
            "pom.xml", """
            <?xml version="1.0"?>
            <!DOCTYPE project [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <project><build><plugins><plugin><artifactId>spotless-maven-plugin</artifactId>
            <configuration><java><eclipse><file>&xxe;</file></eclipse></java></configuration>
            </plugin></plugins></build></project>
            """
        )
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("could not be read"))
    }

    fun testMavenWithoutSpotlessIsNotFound() {
        write("pom.xml", "<project><build><plugins><plugin><artifactId>maven-compiler-plugin</artifactId></plugin></plugins></build></project>")
        assertEquals(BuildConfigDetection.NotFound, BuildConfigDetector.detect(root, root))
    }

    fun testModuleInheritsConfigurationOfParentPom() {
        write("config/eclipse.xml", "<profiles/>")
        write("pom.xml", mavenJava("<eclipse><file>config/eclipse.xml</file></eclipse>"))
        write("module/pom.xml", "<project><artifactId>module</artifactId></project>")
        val moduleSources = File(root, "module/src/main/java").also { it.mkdirs() }

        val config = detected(BuildConfigDetector.detect(moduleSources, root))
        assertEquals(File(root, "pom.xml"), config.buildFile)
        assertEquals(File(root, "config/eclipse.xml"), config.eclipseConfigFile)
    }

    fun testSearchStopsAtBoundary() {
        write("config/eclipse.xml", "<profiles/>")
        write("pom.xml", mavenJava("<eclipse><file>config/eclipse.xml</file></eclipse>"))
        val module = File(root, "module").also { it.mkdirs() }
        assertEquals(BuildConfigDetection.NotFound, BuildConfigDetector.detect(module, module))
    }

    private fun mavenJava(java: String) = """
        <project><build><plugins><plugin>
          <groupId>com.diffplug.spotless</groupId>
          <artifactId>spotless-maven-plugin</artifactId>
          <configuration><java>$java</java></configuration>
        </plugin></plugins></build></project>
        """

    // ---------------------------------------------------------------------------------------------- Gradle Groovy

    fun testGradleGroovyEclipse() {
        val xml = write("config/eclipse.xml", "<profiles/>")
        val importOrder = write("config/java.importorder", "0=java\n")
        write(
            "build.gradle", """
            plugins {
                id 'java'
                id 'com.diffplug.spotless' version '7.0.0'
            }

            java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }

            spotless {
                // configFile 'commented-out.xml'
                java {
                    target 'src/**/*.java'
                    eclipse('4.26').configFile 'config/eclipse.xml'
                    importOrderFile file('config/java.importorder')
                    removeUnusedImports()
                    licenseHeader '/* (C) ${'$'}YEAR */'
                }
            }
            """
        )

        val config = detected(BuildConfigDetector.detect(root, root))
        assertEquals(FormatterType.ECLIPSE, config.formatter)
        assertEquals(xml, config.eclipseConfigFile)
        assertEquals(importOrder, config.importOrderFile)
        assertTrue(config.removeUnusedImports)
        assertEquals(listOf("licenseHeader", "removeUnusedImports"), config.ignoredSteps)
    }

    fun testGradleGroovyGoogleJavaFormatWithParenlessImportOrder() {
        write(
            "build.gradle", """
            spotless {
                java {
                    googleJavaFormat('1.17.0').reflowLongStrings()
                    importOrder 'java', 'javax', ''
                }
            }
            """
        )
        val config = detected(BuildConfigDetector.detect(root, root))
        assertEquals(FormatterType.GOOGLE_JAVA_FORMAT, config.formatter)
        assertEquals(listOf("java", "javax", ""), config.importOrder)
        assertFalse(config.removeUnusedImports)
    }

    fun testGradleGoogleJavaFormatAospIsUnsupported() {
        write("build.gradle", "spotless { java { googleJavaFormat().aosp() } }")
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("AOSP"))
    }

    fun testGradleVariableIsUnsupported() {
        write(
            "build.gradle", """
            def formatterFile = 'config/eclipse.xml'
            spotless { java { eclipse().configFile(formatterFile) } }
            """
        )
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("not a literal path"))
    }

    fun testGradleScriptPluginIsUnsupported() {
        write(
            "build.gradle", """
            plugins { id 'com.diffplug.spotless' version '7.0.0' }
            apply from: 'gradle/spotless.gradle'
            """
        )
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("no literal"))
    }

    fun testGradleWithoutSpotlessIsNotFound() {
        write("build.gradle", "plugins { id 'java' }\njava { withSourcesJar() }")
        assertEquals(BuildConfigDetection.NotFound, BuildConfigDetector.detect(root, root))
    }

    fun testGradleSpotlessWithoutJavaIsNotFound() {
        write("build.gradle", "spotless { kotlin { ktlint() } }")
        assertEquals(BuildConfigDetection.NotFound, BuildConfigDetector.detect(root, root))
    }

    fun testPalantirJavaFormat() {
        write("pom.xml", mavenJava("<palantirJavaFormat><version>2.103.0</version></palantirJavaFormat>"))
        val maven = detected(BuildConfigDetector.detect(root, root))
        assertEquals(FormatterType.PALANTIR_JAVA_FORMAT, maven.formatter)
        assertEquals(emptyList<String>(), maven.ignoredSteps)
        File(root, "pom.xml").delete()

        write("build.gradle", "spotless { java { palantirJavaFormat('2.103.0') } }")
        val gradle = detected(BuildConfigDetector.detect(root, root))
        assertEquals(FormatterType.PALANTIR_JAVA_FORMAT, gradle.formatter)

        // Spotless' palantirJavaFormat() always sorts imports and removes unused imports.
        val state = gradle.applyTo(SpotlessFormatSettings.State().apply { palantirFixImports = false })
        assertEquals(FormatterType.PALANTIR_JAVA_FORMAT, state.formatterType)
        assertTrue(state.palantirFixImports)
    }

    fun testGradlePalantirOtherStyleAndSecondFormatterAreUnsupported() {
        write("build.gradle", "spotless { java { palantirJavaFormat().style(\"AOSP\") } }")
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("PALANTIR"))

        write("build.gradle", "spotless { java { palantirJavaFormat(); googleJavaFormat() } }")
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("more than one"))

        write("build.gradle", "spotless { java { prettier() } }")
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("prettier"))
    }

    fun testGradleSubprojectUsesConfigurationOfRootProject() {
        write("settings.gradle", "include 'app'")
        write("build.gradle", "subprojects {\n  spotless { java { googleJavaFormat() } }\n}")
        write("app/build.gradle", "plugins { id 'com.diffplug.spotless' }")

        val config = detected(BuildConfigDetector.detect(File(root, "app"), root))
        assertEquals(File(root, "build.gradle"), config.buildFile)
        assertEquals(FormatterType.GOOGLE_JAVA_FORMAT, config.formatter)
    }

    fun testUnsupportedModuleConfigurationIsNotOverriddenByParent() {
        write("build.gradle", "spotless { java { googleJavaFormat() } }")
        write("app/build.gradle", "spotless { java { prettier() } }")

        val result = BuildConfigDetector.detect(File(root, "app"), root)
        assertEquals(File(root, "app/build.gradle"), (result as BuildConfigDetection.Unsupported).buildFile)
    }

    // ------------------------------------------------------------------------------------------ Gradle Kotlin DSL

    fun testGradleKotlinDslEclipseWithRootProjectPaths() {
        write("settings.gradle.kts", "rootProject.name = \"demo\"")
        val xml = write("config/eclipse.xml", "<profiles/>")
        write(
            "app/build.gradle.kts", """
            plugins { id("com.diffplug.spotless") }

            /* spotless { java { googleJavaFormat() } } */
            spotless {
                java {
                    target("src/**/*.java")
                    eclipse("4.26").configFile(rootProject.file("config/eclipse.xml"))
                    importOrder("java", "javax", "org", "com", "")
                }
                kotlin { ktfmt() }
            }
            """
        )
        val sources = File(root, "app/src/main/java").also { it.mkdirs() }

        val config = detected(BuildConfigDetector.detect(sources, root))
        assertEquals(File(root, "app/build.gradle.kts"), config.buildFile)
        assertEquals(FormatterType.ECLIPSE, config.formatter)
        assertEquals(xml, config.eclipseConfigFile)
        assertEquals(listOf("java", "javax", "org", "com", ""), config.importOrder)
    }

    fun testGradleKotlinDslTemplatesAndRelativePaths() {
        write("settings.gradle.kts")
        write("app/eclipse.xml", "<profiles/>")
        val importOrder = write("config/java.importorder", "0=java\n")
        write(
            "app/build.gradle.kts", """
            spotless {
                java {
                    eclipse().configFile("eclipse.xml")
                    importOrderFile("${'$'}rootDir/config/java.importorder")
                }
            }
            """
        )
        val config = detected(BuildConfigDetector.detect(File(root, "app"), root))
        assertEquals(File(root, "app/eclipse.xml"), config.eclipseConfigFile)
        assertEquals(importOrder, config.importOrderFile)
        assertNull(config.importOrder)
    }

    fun testGradleKotlinDslGoogleJavaFormat() {
        write(
            "build.gradle.kts", """
            spotless {
                java {
                    googleJavaFormat("1.17.0")
                    removeUnusedImports()
                }
            }
            """
        )
        val config = detected(BuildConfigDetector.detect(root, root))
        assertEquals(FormatterType.GOOGLE_JAVA_FORMAT, config.formatter)
        assertTrue(config.removeUnusedImports)
        assertTrue(config.ignoredSteps.isEmpty())
    }

    fun testGradleUnknownTemplateIsUnsupported() {
        write("build.gradle.kts", "spotless { java { eclipse().configFile(\"\${buildDir}/eclipse.xml\") } }")
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("not a literal path"))
    }

    fun testGradleWithoutFormatterIsUnsupported() {
        write("build.gradle.kts", "spotless { java { importOrder() } }")
        assertTrue(unsupported(BuildConfigDetector.detect(root, root)).contains("no supported Java formatter"))
    }

    // ---------------------------------------------------------------------------------------------------- helpers

    fun testStringLiteral() {
        assertEquals("a/b.xml", BuildConfigDetector.stringLiteral("'a/b.xml'"))
        assertEquals("a/b.xml", BuildConfigDetector.stringLiteral("\"a/b.xml\""))
        assertNull(BuildConfigDetector.stringLiteral("\"\$x/b.xml\""))
        assertEquals("\$x/b.xml", BuildConfigDetector.stringLiteral("'\$x/b.xml'"))
        assertNull(BuildConfigDetector.stringLiteral("\"a\" + \"b\""))
        assertNull(BuildConfigDetector.stringLiteral("path"))
    }

    fun testStripCommentsKeepsStrings() {
        val stripped = BuildConfigDetector.stripComments("a(\"http://x\") // comment\n/* block */ b()")
        assertTrue(stripped.contains("http://x"))
        assertFalse(stripped.contains("comment"))
        assertFalse(stripped.contains("block"))
    }

    fun testApplyToOverridesFormatterSettings() {
        val state = SpotlessFormatSettings.State().apply {
            useBuildConfiguration = true
            useSpotlessConfig = true
            formatterXmlPath = "ide.xml"
            formatterProfile = "IDE"
            importOrderPath = "ide.importorder"
        }
        val config = BuildJavaConfig(
            buildFile = File(root, "pom.xml"),
            formatter = FormatterType.ECLIPSE,
            importOrder = listOf("java", "")
        )

        val effective = config.applyTo(state)
        assertEquals(SpotlessFormatSettings.ConfigurationMode.FORMATTER, effective.configurationMode)
        assertEquals(FormatterType.ECLIPSE, effective.formatterType)
        assertEquals("", effective.formatterXmlPath)
        assertEquals("", effective.formatterProfile)
        assertEquals("", effective.importOrderPath)
        assertEquals(listOf("java", ""), effective.inlineImportOrder)
        assertTrue(effective.fromBuildConfiguration)
        // The stored settings are not modified.
        assertEquals("ide.xml", state.formatterXmlPath)
        assertFalse(state.fromBuildConfiguration)
    }
}
