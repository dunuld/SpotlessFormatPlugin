package de.spotlessformatplugin.services.formatters

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.spotlessformatplugin.services.DocumentUpdater
import de.spotlessformatplugin.services.SpotlessNotifier
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import java.io.File

class EclipseFormatterTest : BasePlatformTestCase() {

    private lateinit var eclipseFormatter: EclipseFormatter
    private lateinit var tempDir: File

    override fun setUp() {
        super.setUp()
        tempDir = java.nio.file.Files.createTempDirectory("spotlessTest").toFile()
        val notifier = SpotlessNotifier(project)
        eclipseFormatter = EclipseFormatter(project, notifier)
    }

    /** Formats the file's text and writes the result back so assertions can use psiFile.text. */
    private fun format(psiFile: PsiFile, settings: SpotlessFormatSettings.State, javaRelease: Int? = null) {
        val result = eclipseFormatter.format(psiFile.virtualFile, psiFile.text, settings, javaRelease) ?: return
        WriteCommandAction.runWriteCommandAction(project) {
            val document = PsiDocumentManager.getInstance(project).getDocument(psiFile)!!
            DocumentUpdater.applyMinimalChanges(document, result)
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }
    }

    override fun tearDown() {
        try {
            tempDir.deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    fun testFormatJavaFile() {
        val formatterFile = File(tempDir, "formatter.xml")
        formatterFile.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <profiles version="13">
                <profile kind="CodeFormatterProfile" name="TestProfile" version="13">
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.char" value="space"/>
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.size" value="4"/>
                    <setting id="org.eclipse.jdt.core.formatter.indentation.size" value="4"/>
                </profile>
            </profiles>
            """.trimIndent()
        )
        val importOrderFile = File(tempDir, "import.order")
        importOrderFile.createNewFile()

        val settings = SpotlessFormatSettings.State()
        settings.formatterXmlPath = formatterFile.absolutePath
        settings.importOrderPath = importOrderFile.absolutePath

        val before = """
            public class Test {
            public void test() {
            int i = 0;
            }
            }
        """.trimIndent()

        val psiFile = myFixture.configureByText("Test.java", before)
        format(psiFile, settings)

        val after = "public class Test {\n    public void test() {\n        int i = 0;\n    }\n}\n"

        assertEquals(after, psiFile.text)
    }

    fun testBuildConfigurationWithDefaultsAndInlineImportOrder() {
        val settings = SpotlessFormatSettings.State()
        settings.fromBuildConfiguration = true
        settings.inlineImportOrder = listOf("java", "org", "")

        val before = """
            import org.example.B;
            import com.example.C;
            import java.util.List;
            public class Test {
            List<B> b;
            C c;
            }
        """.trimIndent()

        val psiFile = myFixture.configureByText("Test.java", before)
        format(psiFile, settings)

        val text = psiFile.text
        assertTrue(text, text.indexOf("import java.util.List;") < text.indexOf("import org.example.B;"))
        assertTrue(text, text.indexOf("import org.example.B;") < text.indexOf("import com.example.C;"))
        // The Eclipse default formatter indents with tabs.
        assertTrue(text, text.contains("\n\tList<B> b;"))
    }

    fun testOptimizeImportsDoesNotCrash() {
        val formatterFile = File(tempDir, "formatter.xml")
        formatterFile.createNewFile()
        val importOrderFile = File(tempDir, "import.order")
        importOrderFile.createNewFile()

        val settings = SpotlessFormatSettings.State()
        settings.formatterXmlPath = formatterFile.absolutePath
        settings.importOrderPath = importOrderFile.absolutePath

        val withUnused = """
            import java.util.List;
            import java.util.ArrayList;
            import java.util.Collections;

            public class Test {
                ArrayList<String> list = new ArrayList<>();
            }
        """.trimIndent()

        val psiFile = myFixture.configureByText("Test.java", withUnused)
        format(psiFile, settings)

        assertTrue(psiFile.text.contains("public class Test"))
    }

    fun testFormatJavaFileWithCustomImportOrder() {
        val formatterFile = File(tempDir, "formatter.xml")
        formatterFile.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <profiles version="13">
                <profile kind="CodeFormatterProfile" name="TestProfile" version="13">
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.char" value="space"/>
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.size" value="2"/>
                    <setting id="org.eclipse.jdt.core.formatter.indentation.size" value="2"/>
                </profile>
            </profiles>
            """.trimIndent()
        )
        val importOrderFile = File(tempDir, "custom.importorder")
        importOrderFile.writeText(
            """
            #Organize Import Order
            0=java
            1=javax
            2=org
            3=com
            """.trimIndent()
        )

        val settings = SpotlessFormatSettings.State()
        settings.formatterXmlPath = formatterFile.absolutePath
        settings.importOrderPath = importOrderFile.absolutePath

        val before = """
            import com.example.Foo;
            import java.util.List;
            public class Test {
              List<Foo> list;
            }
        """.trimIndent()

        val psiFile = myFixture.configureByText("Test.java", before)
        format(psiFile, settings)

        val expected = "import java.util.List;\n\nimport com.example.Foo;\n\npublic class Test {\n  List<Foo> list;\n}\n"
        assertEquals(expected, psiFile.text)
    }

    fun testFormatJavaFileWithPropertiesConfig() {
        val formatterFile = File(tempDir, "formatter.properties")
        formatterFile.writeText(
            """
            org.eclipse.jdt.core.formatter.tabulation.char=space
            org.eclipse.jdt.core.formatter.tabulation.size=2
            org.eclipse.jdt.core.formatter.indentation.size=2
            """.trimIndent()
        )
        val importOrderFile = File(tempDir, "import.order")
        importOrderFile.createNewFile()

        val settings = SpotlessFormatSettings.State()
        settings.formatterXmlPath = formatterFile.absolutePath
        settings.importOrderPath = importOrderFile.absolutePath

        val before = """
            public class Test {
            void run() {
            int x = 1;
            }
            }
        """.trimIndent()

        val psiFile = myFixture.configureByText("Test.java", before)
        format(psiFile, settings)

        val expected = "public class Test {\n  void run() {\n    int x = 1;\n  }\n}\n"
        assertEquals(expected, psiFile.text)
    }

    fun testFormatXmlFile() {
        val settings = SpotlessFormatSettings.State()
        val before = "<root><item/></root>"
        val psiFile = myFixture.configureByText("test.xml", before)

        format(psiFile, settings)

        assertTrue(psiFile.text.contains("<root>"))
    }

    fun testFormatKotlinFile() {
        val settings = SpotlessFormatSettings.State()
        val before = "class Test{fun test(){}}"
        val psiFile = myFixture.configureByText("Test.kt", before)

        format(psiFile, settings)

        assertTrue(psiFile.text.contains("fun test()"))
    }

    fun testFormatJavaFileWithMalformedXmlFallsBackGracefully() {
        val formatterFile = File(tempDir, "malformed.xml")
        formatterFile.writeText("<invalid xml>>>")
        val importOrderFile = File(tempDir, "import.order")
        importOrderFile.createNewFile()

        val settings = SpotlessFormatSettings.State()
        settings.formatterXmlPath = formatterFile.absolutePath
        settings.importOrderPath = importOrderFile.absolutePath

        val before = "public class Test { void test() {} }"
        val psiFile = myFixture.configureByText("Test.java", before)

        format(psiFile, settings)

        assertTrue(psiFile.text.contains("public class Test"))
    }

    fun testFormatOnlyChangedLines() {
        val formatterFile = File(tempDir, "formatter.xml")
        formatterFile.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <profiles version="13">
                <profile kind="CodeFormatterProfile" name="TestProfile" version="13">
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.char" value="space"/>
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.size" value="4"/>
                    <setting id="org.eclipse.jdt.core.formatter.indentation.size" value="4"/>
                </profile>
            </profiles>
            """.trimIndent()
        )
        val settings = SpotlessFormatSettings.State()
        settings.formatterXmlPath = formatterFile.absolutePath

        val lines = listOf(
            "public class Test {",
            "public void a() {   ",
            "int i  =  0;",
            "}",
            "public void b() {",
            "int j  =  1;   ",
            "}",
            "}",
            ""
        )
        val before = lines.joinToString("\n")
        val psiFile = myFixture.configureByText("Test.java", before)

        val result = eclipseFormatter.format(psiFile.virtualFile, before, settings, changedLines = listOf(LineRange(5, 6)))!!

        // Eclipse indents the changed line relative to the (unformatted) surrounding code.
        val expected = lines.toMutableList().also { it[5] = "    int j = 1;" }.joinToString("\n")
        assertEquals(expected, result)
    }

    fun testFormatOnlyChangedLinesWithBuildConfiguration() {
        // Settings read from the build file: Eclipse defaults (eclipse() without a file) and an inline import order.
        val settings = SpotlessFormatSettings.State()
        settings.fromBuildConfiguration = true
        settings.inlineImportOrder = listOf("java", "com")
        val lines = listOf(
            "import com.example.Foo;",
            "import java.util.List;",
            "",
            "class Build {",
            "void run() {",
            "int j  =  1;",
            "}",
            "}",
            ""
        )
        val before = lines.joinToString("\n")
        val psiFile = myFixture.configureByText("Build.java", before)

        val result = eclipseFormatter.format(psiFile.virtualFile, before, settings, changedLines = listOf(LineRange(5, 6)))!!

        // The import order applies to the whole file, the Eclipse defaults format the changed line.
        assertTrue(result, result.startsWith("import java.util.List;\n\nimport com.example.Foo;\n"))
        assertTrue(result, result.lines().any { it.trim() == "int j = 1;" })
        assertTrue(result, result.contains("\nvoid run() {\n"))
    }

    fun testFormatOnlyChangedLinesOfNonJavaFile() {
        val settings = SpotlessFormatSettings.State()
        val before = "<a>  \n<b/>  \n</a>"
        val psiFile = myFixture.configureByText("test.xml", before)

        val result = eclipseFormatter.format(psiFile.virtualFile, before, settings, changedLines = listOf(LineRange(1, 2)))

        assertEquals("<a>  \n<b/>\n</a>", result)
    }

    fun testGetProfileNames() {
        val xmlFile = File(tempDir, "multi_profiles.xml")
        xmlFile.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <profiles version="13">
                <profile kind="CodeFormatterProfile" name="ProfileTwoSpaces" version="13">
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.char" value="space"/>
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.size" value="2"/>
                    <setting id="org.eclipse.jdt.core.formatter.indentation.size" value="2"/>
                </profile>
                <profile kind="CodeFormatterProfile" name="ProfileFourSpaces" version="13">
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.char" value="space"/>
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.size" value="4"/>
                    <setting id="org.eclipse.jdt.core.formatter.indentation.size" value="4"/>
                </profile>
            </profiles>
            """.trimIndent()
        )

        val profileNames = EclipseFormatter.getProfileNames(xmlFile)
        assertEquals(listOf("ProfileTwoSpaces", "ProfileFourSpaces"), profileNames)

        val nonExistent = EclipseFormatter.getProfileNames(File(tempDir, "non_existent.xml"))
        assertTrue(nonExistent.isEmpty())

        val invalidXml = File(tempDir, "invalid.xml")
        invalidXml.writeText("invalid")
        assertTrue(EclipseFormatter.getProfileNames(invalidXml).isEmpty())
    }

    fun testFormatJavaFileWithSelectedProfile() {
        val formatterFile = File(tempDir, "multi_profiles.xml")
        formatterFile.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <profiles version="13">
                <profile kind="CodeFormatterProfile" name="TwoSpaces" version="13">
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.char" value="space"/>
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.size" value="2"/>
                    <setting id="org.eclipse.jdt.core.formatter.indentation.size" value="2"/>
                </profile>
                <profile kind="CodeFormatterProfile" name="FourSpaces" version="13">
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.char" value="space"/>
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.size" value="4"/>
                    <setting id="org.eclipse.jdt.core.formatter.indentation.size" value="4"/>
                </profile>
            </profiles>
            """.trimIndent()
        )
        val importOrderFile = File(tempDir, "import.order")
        importOrderFile.createNewFile()

        val before = """
            public class Test {
            public void test() {
            int i = 0;
            }
            }
        """.trimIndent()

        // Format with TwoSpaces profile
        val settingsTwo = SpotlessFormatSettings.State()
        settingsTwo.formatterXmlPath = formatterFile.absolutePath
        settingsTwo.formatterProfile = "TwoSpaces"
        settingsTwo.importOrderPath = importOrderFile.absolutePath

        val psiFileTwo = myFixture.configureByText("TestTwo.java", before)
        format(psiFileTwo, settingsTwo)
        val expectedTwo = "public class Test {\n  public void test() {\n    int i = 0;\n  }\n}\n"
        assertEquals(expectedTwo, psiFileTwo.text)

        // Format with FourSpaces profile
        val settingsFour = SpotlessFormatSettings.State()
        settingsFour.formatterXmlPath = formatterFile.absolutePath
        settingsFour.formatterProfile = "FourSpaces"
        settingsFour.importOrderPath = importOrderFile.absolutePath

        val psiFileFour = myFixture.configureByText("TestFour.java", before)
        format(psiFileFour, settingsFour)
        val expectedFour = "public class Test {\n    public void test() {\n        int i = 0;\n    }\n}\n"
        assertEquals(expectedFour, psiFileFour.text)

        // Fallback when unknown profile name is supplied
        val settingsFallback = SpotlessFormatSettings.State()
        settingsFallback.formatterXmlPath = formatterFile.absolutePath
        settingsFallback.formatterProfile = "UnknownProfile"
        settingsFallback.importOrderPath = importOrderFile.absolutePath

        val psiFileFallback = myFixture.configureByText("TestFallback.java", before)
        format(psiFileFallback, settingsFallback)
        assertEquals(expectedTwo, psiFileFallback.text)
    }

    fun testRelativePathsAreResolvedAgainstProjectRoot() {
        val baseDir = File(project.basePath!!)
        val configDir = File(baseDir, "spotless-test-config")
        configDir.mkdirs()
        try {
            File(configDir, "formatter.xml").writeText(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <profiles version="13">
                    <profile kind="CodeFormatterProfile" name="TwoSpaces" version="13">
                        <setting id="org.eclipse.jdt.core.formatter.tabulation.char" value="space"/>
                        <setting id="org.eclipse.jdt.core.formatter.tabulation.size" value="2"/>
                        <setting id="org.eclipse.jdt.core.formatter.indentation.size" value="2"/>
                    </profile>
                </profiles>
                """.trimIndent()
            )
            val settings = SpotlessFormatSettings.State()
            settings.formatterXmlPath = "spotless-test-config/formatter.xml"

            val psiFile = myFixture.configureByText("Relative.java", "class Relative {\nvoid run() {\n}\n}")
            format(psiFile, settings)

            assertEquals("class Relative {\n  void run() {\n  }\n}\n", psiFile.text)
        } finally {
            configDir.deleteRecursively()
        }
    }

    fun testUsesJavaReleaseOfTheFileForParsing() {
        val formatterFile = File(tempDir, "formatter.xml")
        formatterFile.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <profiles version="13">
                <profile kind="CodeFormatterProfile" name="Default" version="13">
                    <setting id="org.eclipse.jdt.core.formatter.tabulation.char" value="space"/>
                </profile>
            </profiles>
            """.trimIndent()
        )
        val settings = SpotlessFormatSettings.State()
        settings.formatterXmlPath = formatterFile.absolutePath

        // Record patterns in switch need Java 21; the source level is now taken from the file's module.
        val before = "class Test {\nString f(Object o) {\nreturn switch (o) {\ncase Point(int x, int y) -> \"p\";\ndefault -> \"o\";\n};\n}\nrecord Point(int x, int y) {}\n}"
        val formatted = eclipseFormatter.format(myFixture.configureByText("Test.java", before).virtualFile, before, settings, 21)

        assertNotNull(formatted)
        assertTrue(formatted!!.contains("case Point(int x, int y) -> \"p\";"))
        assertTrue(formatted != before)
    }

    private fun profileXml(indent: Int) = """
        <?xml version="1.0" encoding="UTF-8"?>
        <profiles version="13">
            <profile kind="CodeFormatterProfile" name="P" version="13">
                <setting id="org.eclipse.jdt.core.formatter.tabulation.char" value="space"/>
                <setting id="org.eclipse.jdt.core.formatter.tabulation.size" value="$indent"/>
                <setting id="org.eclipse.jdt.core.formatter.indentation.size" value="$indent"/>
            </profile>
        </profiles>
    """.trimIndent()

    fun testReusesFormatterWhileConfigurationIsUnchanged() {
        val formatterFile = File(tempDir, "formatter.xml")
        formatterFile.writeText(profileXml(2))
        val importOrderFile = File(tempDir, "custom.importorder")
        importOrderFile.writeText("0=java\n1=com\n")

        val settings = SpotlessFormatSettings.State()
        settings.formatterXmlPath = formatterFile.absolutePath
        settings.importOrderPath = importOrderFile.absolutePath

        val file = myFixture.configureByText("Cached.java", "class Cached {}").virtualFile
        val before = "class Cached {\nvoid run() {\n}\n}"
        val expected = "class Cached {\n  void run() {\n  }\n}\n"

        assertEquals(expected, eclipseFormatter.format(file, before, settings, 21))
        assertEquals(expected, eclipseFormatter.format(file, before, settings, 21))
        assertEquals(expected, eclipseFormatter.format(file, before, settings.copy(), 21))
        assertEquals(1, eclipseFormatter.formatterCreations)
    }

    fun testRebuildsFormatterWhenConfigurationFileChanges() {
        val formatterFile = File(tempDir, "formatter.xml")
        formatterFile.writeText(profileXml(2))
        assertTrue(formatterFile.setLastModified(1_000_000L))

        val settings = SpotlessFormatSettings.State()
        settings.formatterXmlPath = formatterFile.absolutePath

        val file = myFixture.configureByText("Changed.java", "class Changed {}").virtualFile
        val before = "class Changed {\nvoid run() {\n}\n}"

        assertEquals("class Changed {\n  void run() {\n  }\n}\n", eclipseFormatter.format(file, before, settings))
        assertEquals(1, eclipseFormatter.formatterCreations)

        // Same size, only the modification time tells that the file has changed.
        formatterFile.writeText(profileXml(4))
        assertTrue(formatterFile.setLastModified(2_000_000L))

        assertEquals("class Changed {\n    void run() {\n    }\n}\n", eclipseFormatter.format(file, before, settings))
        assertEquals(2, eclipseFormatter.formatterCreations)
    }

    fun testRebuildsFormatterWhenImportOrderFileChanges() {
        val importOrderFile = File(tempDir, "custom.importorder")
        importOrderFile.writeText("0=java\n1=com\n")
        assertTrue(importOrderFile.setLastModified(1_000_000L))

        val settings = SpotlessFormatSettings.State()
        settings.importOrderPath = importOrderFile.absolutePath

        val before = "import com.example.Foo;\nimport java.util.List;\n\nclass Imports {}\n"
        val file = myFixture.configureByText("Imports.java", before).virtualFile

        assertEquals("import java.util.List;\n\nimport com.example.Foo;\n\nclass Imports {}\n", eclipseFormatter.format(file, before, settings))

        importOrderFile.writeText("0=com\n1=java\n")
        assertTrue(importOrderFile.setLastModified(2_000_000L))

        assertEquals("import com.example.Foo;\n\nimport java.util.List;\n\nclass Imports {}\n", eclipseFormatter.format(file, before, settings))
        assertEquals(2, eclipseFormatter.formatterCreations)
    }

    fun testRebuildsFormatterWhenSettingsChange() {
        val formatterFile = File(tempDir, "formatter.xml")
        formatterFile.writeText(profileXml(2))

        val settings = SpotlessFormatSettings.State()
        settings.formatterXmlPath = formatterFile.absolutePath
        val file = myFixture.configureByText("Settings.java", "class Settings {}").virtualFile
        val text = "class Settings {}"

        eclipseFormatter.format(file, text, settings, 17)
        eclipseFormatter.format(file, text, settings, 21)
        assertEquals("a different Java release needs a new formatter", 2, eclipseFormatter.formatterCreations)

        eclipseFormatter.format(file, text, settings.copy().also { it.formatterProfile = "Other" }, 21)
        assertEquals("a different profile needs a new formatter", 3, eclipseFormatter.formatterCreations)

        eclipseFormatter.format(file, text, settings.copy().also { it.formatterXmlPath = "" }, 21)
        assertEquals("a removed configuration needs a new formatter", 4, eclipseFormatter.formatterCreations)
    }

    fun testRebuildsFormatterWhenBuildConfigurationChanges() {
        val before = "import com.example.Foo;\nimport java.util.List;\n\nclass Build {}\n"
        val file = myFixture.configureByText("Build.java", before).virtualFile

        val settings = SpotlessFormatSettings.State()
        settings.fromBuildConfiguration = true
        settings.inlineImportOrder = listOf("java", "com")
        // Only the import block is compared: with the Eclipse defaults the class body is reformatted as well.
        val javaFirst = eclipseFormatter.format(file, before, settings, 21)
        assertTrue(javaFirst, javaFirst!!.startsWith("import java.util.List;\n\nimport com.example.Foo;\n"))
        assertEquals(1, eclipseFormatter.formatterCreations)

        // An import order changed in the build file must not reuse the formatter of the old order.
        settings.inlineImportOrder = listOf("com", "java")
        val comFirst = eclipseFormatter.format(file, before, settings, 21)
        assertTrue(comFirst, comFirst!!.startsWith("import com.example.Foo;\n\nimport java.util.List;\n"))
        assertEquals(2, eclipseFormatter.formatterCreations)

        // Eclipse defaults from the build file differ from the IDE settings without a formatter XML.
        settings.fromBuildConfiguration = false
        eclipseFormatter.format(file, before, settings, 21)
        assertEquals(3, eclipseFormatter.formatterCreations)
    }

    fun testJavaSourceLevelMapping() {
        assertEquals("1.8", EclipseFormatter.javaSourceLevel(8))
        assertEquals("17", EclipseFormatter.javaSourceLevel(null))
        assertEquals("21", EclipseFormatter.javaSourceLevel(21))
        // Never exceeds what the bundled JDT supports
        val capped = EclipseFormatter.javaSourceLevel(999)
        assertTrue(capped.toInt() < 999)
    }
}
