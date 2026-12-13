package de.spotlessformatplugin.services.formatters

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.spotlessformatplugin.services.SpotlessNotifier
import de.spotlessformatplugin.settings.SpotlessFormatSettings

/**
 * The test JVM gets no --add-exports/--add-opens for jdk.compiler, so these tests also verify that the plugin grants
 * palantir-java-format the required access at runtime (as it must in the IDE).
 */
class PalantirJavaFormatFormatterTest : BasePlatformTestCase() {

    private lateinit var formatter: PalantirJavaFormatFormatter

    override fun setUp() {
        super.setUp()
        formatter = PalantirJavaFormatFormatter(SpotlessNotifier(project))
    }

    fun testFormatJavaFileWithPalantirStyle() {
        val settings = SpotlessFormatSettings.State()
        val before = "public class Test { public void test() {} }"
        val file = myFixture.configureByText("Test.java", before).virtualFile

        // Palantir style indents with four spaces (google-java-format uses two).
        assertEquals("public class Test {\n    public void test() {}\n}\n", formatter.format(file, before, settings))
    }

    fun testLongLinesUpTo120CharactersAreKept() {
        val before = "class T { void m() { foo(aaaaaaaaaaaaaaaaaaaa, bbbbbbbbbbbbbbbbbbbbbbbbbbbbbb, cccccccccccccccccccccccccccc, dddddddddddddddddddd); } }"
        val file = myFixture.configureByText("T.java", before).virtualFile

        val formatted = formatter.format(file, before, SpotlessFormatSettings.State())
        assertEquals(
            "class T {\n    void m() {\n        foo(aaaaaaaaaaaaaaaaaaaa, bbbbbbbbbbbbbbbbbbbbbbbbbbbbbb, cccccccccccccccccccccccccccc, dddddddddddddddddddd);\n    }\n}\n",
            formatted
        )
    }

    fun testFixImportsRemovesUnusedAndSortsImports() {
        val before = "import java.util.List;\nimport java.util.ArrayList;\nimport java.util.Map;\n\nclass Test { ArrayList<String> a; List<String> b; }\n"
        val file = myFixture.configureByText("Imports.java", before).virtualFile

        val settings = SpotlessFormatSettings.State()
        val fixed = formatter.format(file, before, settings)!!
        assertTrue(fixed.startsWith("import java.util.ArrayList;\nimport java.util.List;\n\n"))
        assertFalse(fixed.contains("java.util.Map"))

        settings.palantirFixImports = false
        val untouched = formatter.format(file, before, settings)!!
        assertTrue(untouched.startsWith("import java.util.List;\nimport java.util.ArrayList;\nimport java.util.Map;\n"))
    }

    fun testGjfImportOptionDoesNotAffectPalantir() {
        val before = "import java.util.Map;\n\nclass Test {}\n"
        val file = myFixture.configureByText("Unused.java", before).virtualFile

        val settings = SpotlessFormatSettings.State()
        settings.gjfFixImports = false
        assertFalse(formatter.format(file, before, settings)!!.contains("java.util.Map"))
    }

    fun testFormatNonJavaFileSkipped() {
        val before = "const a = 1;"
        val file = myFixture.configureByText("test.js", before).virtualFile
        assertNull(formatter.format(file, before, SpotlessFormatSettings.State()))
    }

    fun testSyntaxErrorReturnsNull() {
        val before = "class Test { void run( { }"
        val file = myFixture.configureByText("Broken.java", before).virtualFile
        assertNull(formatter.format(file, before, SpotlessFormatSettings.State()))
    }

    fun testBundledVersionIsKnown() {
        assertFalse(PalantirJavaFormatFormatter.BUNDLED_VERSION == "unknown")
    }
}
