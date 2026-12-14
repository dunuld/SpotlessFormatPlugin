package de.spotlessformatplugin.services.formatters

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.spotlessformatplugin.services.SpotlessNotifier
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import java.io.File
import java.time.Year

class LicenseHeaderFormatterTest : BasePlatformTestCase() {

    private lateinit var formatter: LicenseHeaderFormatter
    private lateinit var tempDir: File

    override fun setUp() {
        super.setUp()
        tempDir = java.nio.file.Files.createTempDirectory("spotlessLicenseTest").toFile()
        formatter = LicenseHeaderFormatter(project, SpotlessNotifier(project))
    }

    override fun tearDown() {
        try {
            tempDir.deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    private fun settingsWithHeader(header: String): SpotlessFormatSettings.State {
        val headerFile = File(tempDir, "license-header.txt").apply { writeText(header) }
        return SpotlessFormatSettings.State().also { it.licenseHeaderPath = headerFile.absolutePath }
    }

    fun testReplacesExistingHeader() {
        val settings = settingsWithHeader("/* Licensed under the Apache License */\n")
        val before = "// old header\npackage a;\n\nclass A {}\n"
        val file = myFixture.configureByText("A.java", before).virtualFile

        assertEquals("/* Licensed under the Apache License */\npackage a;\n\nclass A {}\n", formatter.format(file, before, settings))
    }

    fun testYearTokenUsesCurrentYearAndPreservesExistingYear() {
        val settings = settingsWithHeader("/* Copyright \$YEAR Example */\n")
        val file = myFixture.configureByText("A.java", "package a;\n").virtualFile

        assertEquals("/* Copyright ${Year.now().value} Example */\npackage a;\n", formatter.format(file, "package a;\n", settings))

        val existing = "/* Copyright 2020 Example */\npackage a;\n"
        assertEquals(existing, formatter.format(file, existing, settings))
    }

    fun testFileWithoutPackageGetsHeader() {
        val settings = settingsWithHeader("/* Header */\n")
        val file = myFixture.configureByText("A.java", "class A {}\n").virtualFile

        assertEquals("/* Header */\nclass A {}\n", formatter.format(file, "class A {}\n", settings))
    }

    fun testNoHeaderConfiguredLeavesTextUnchanged() {
        val before = "// comment\npackage a;\n"
        val file = myFixture.configureByText("A.java", before).virtualFile
        assertEquals(before, formatter.format(file, before, SpotlessFormatSettings.State()))
    }

    fun testNonJavaFilesAreNotChanged() {
        val settings = settingsWithHeader("/* Header */\n")
        val before = "<root/>\n"
        val file = myFixture.configureByText("test.xml", before).virtualFile
        assertEquals(before, formatter.format(file, before, settings))
    }

    fun testRelativeHeaderPathIsResolvedAgainstProjectRoot() {
        val baseDir = File(project.basePath!!)
        val configDir = File(baseDir, "license-config").apply { mkdirs() }
        try {
            File(configDir, "HEADER").writeText("/* Relative */\n")
            val settings = SpotlessFormatSettings.State().also { it.licenseHeaderPath = "license-config/HEADER" }
            val file = myFixture.configureByText("A.java", "package a;\n").virtualFile

            assertEquals("/* Relative */\npackage a;\n", formatter.format(file, "package a;\n", settings))
        } finally {
            configDir.deleteRecursively()
        }
    }
}
