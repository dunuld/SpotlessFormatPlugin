package de.spotlessformatplugin.services.formatters

import junit.framework.TestCase

/** Pure tests without IDE or VCS: text + changed lines -> formatted text. */
class ChangedLinesTest : TestCase() {

    fun testLineCount() {
        assertEquals(1, ChangedLines.lineCount(""))
        assertEquals(1, ChangedLines.lineCount("a"))
        assertEquals(2, ChangedLines.lineCount("a\n"))
        assertEquals(3, ChangedLines.lineCount("a\nb\nc"))
    }

    fun testNormalizeSortsMergesAndClips() {
        val ranges = listOf(LineRange(5, 7), LineRange(0, 1), LineRange(1, 2), LineRange(6, 9), LineRange(3, 3), LineRange(20, 30))
        assertEquals(listOf(LineRange(0, 2), LineRange(5, 8)), ChangedLines.normalize(ranges, 8))
    }

    fun testToCharRegionsCoversWholeLinesWithoutLineBreak() {
        val text = "aa\nbbb\ncc\nd"
        assertEquals(listOf(3 until 6), ChangedLines.toCharRegions(text, listOf(LineRange(1, 2))))
        assertEquals(listOf(3 until 9), ChangedLines.toCharRegions(text, listOf(LineRange(1, 3))))
        assertEquals(listOf(0 until 2, 10 until 11), ChangedLines.toCharRegions(text, listOf(LineRange(3, 4), LineRange(0, 1))))
    }

    fun testTrimTrailingWhitespaceOnlyOnChangedLines() {
        val text = "a  \nb \t\nc  \n"
        assertEquals("a  \nb\nc  \n", ChangedLines.trimTrailingWhitespace(text, listOf(LineRange(1, 2))))
        assertEquals(text, ChangedLines.trimTrailingWhitespace(text, emptyList()))
    }

    fun testFinalNewlineOnlyIfEndOfFileChanged() {
        assertEquals("a\nb", ChangedLines.ensureFinalNewline("a\nb", listOf(LineRange(0, 1))))
        assertEquals("a\nb\n", ChangedLines.ensureFinalNewline("a\nb", listOf(LineRange(1, 2))))
        // Blank lines after the last content line count as end of file.
        assertEquals("a\nb\n", ChangedLines.ensureFinalNewline("a\nb\n\n\n", listOf(LineRange(3, 4))))
        assertEquals("a\nb\n\n\n", ChangedLines.ensureFinalNewline("a\nb\n\n\n", listOf(LineRange(0, 1))))
    }

    fun testFormatPassesRegionsOfChangedLinesAfterGenericSteps() {
        val text = "keep  \nchange  \nkeep  \nlast"
        var receivedRegions: List<IntRange>? = null
        val result = ChangedLines.format(
            text,
            listOf(LineRange(1, 2), LineRange(3, 4)),
            formatRegions = { source, regions ->
                receivedRegions = regions
                regions.reversed().fold(source) { acc, region ->
                    acc.replaceRange(region, acc.substring(region).uppercase())
                }
            }
        )
        assertEquals("keep  \nCHANGE\nkeep  \nLAST\n", result)
        assertEquals(listOf(7 until 13, 21 until 25), receivedRegions)
    }

    fun testFormatAppliesWholeFileStepsAfterRegions() {
        val result = ChangedLines.format(
            "b\na  \n",
            listOf(LineRange(1, 2)),
            wholeFileSteps = listOf { source -> source.lines().filter { it.isNotEmpty() }.sorted().joinToString("\n", postfix = "\n") }
        )
        assertEquals("a\nb\n", result)
    }

    fun testFormatWithoutChangedLinesReturnsTextUnchanged() {
        var called = false
        val text = "a  \nb  "
        val result = ChangedLines.format(text, emptyList(), formatRegions = { source, _ -> called = true; source })
        assertEquals(text, result)
        assertFalse(called)
    }

    fun testEmptyChangedLinesAreNotPassedAsRegions() {
        var receivedRegions: List<IntRange>? = null
        ChangedLines.format("a\n   \nb\n", listOf(LineRange(1, 2)), formatRegions = { source, regions ->
            receivedRegions = regions
            source
        })
        // The changed line only contained whitespace, which has been trimmed - nothing left to format.
        assertNull(receivedRegions)
    }
}
