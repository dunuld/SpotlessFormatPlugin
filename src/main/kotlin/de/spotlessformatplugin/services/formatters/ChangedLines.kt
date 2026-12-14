package de.spotlessformatplugin.services.formatters

/** Half-open range of 0-based line numbers `[start, end)`. */
data class LineRange(val start: Int, val end: Int) {
    init {
        require(start in 0..end) { "Invalid line range [$start, $end)" }
    }

    val isEmpty: Boolean get() = start == end

    operator fun contains(line: Int): Boolean = line in start until end
}

/**
 * Pure helpers for "format only changed lines". They work on Unix line separators (`\n`), like IntelliJ documents,
 * and know nothing about VCS: callers pass the changed lines (e.g. from the line status tracker).
 *
 * Steps that work line by line (trailing whitespace) only touch changed lines. Formatters get the character regions
 * that cover the changed lines (from the start of the first to the end of the last line, without the line break).
 */
object ChangedLines {

    /** Number of lines as IntelliJ counts them: a text ending with `\n` has an empty last line. */
    fun lineCount(text: CharSequence): Int = text.count { it == '\n' } + 1

    /** Sorts the ranges, clips them to the text and merges overlapping or adjacent ranges. Empty ranges are dropped. */
    fun normalize(ranges: Collection<LineRange>, lineCount: Int): List<LineRange> {
        val result = mutableListOf<LineRange>()
        for (range in ranges.sortedBy { it.start }) {
            val start = range.start.coerceAtMost(lineCount)
            val end = range.end.coerceAtMost(lineCount)
            if (start >= end) continue
            val last = result.lastOrNull()
            if (last != null && start <= last.end) {
                result[result.lastIndex] = LineRange(last.start, maxOf(last.end, end))
            } else {
                result.add(LineRange(start, end))
            }
        }
        return result
    }

    /** Offsets at which each line starts. */
    fun lineStartOffsets(text: CharSequence): IntArray {
        val offsets = IntArray(lineCount(text))
        var line = 1
        for (i in text.indices) {
            if (text[i] == '\n') offsets[line++] = i + 1
        }
        return offsets
    }

    /**
     * Character regions `[start, endExclusive)` covering the given lines, without the line break of the last line.
     * Ranges are normalized first, so the regions are sorted and do not overlap.
     */
    fun toCharRegions(text: CharSequence, ranges: Collection<LineRange>): List<IntRange> {
        val starts = lineStartOffsets(text)
        return normalize(ranges, starts.size).map { range ->
            val start = starts[range.start]
            val end = if (range.end < starts.size) starts[range.end] - 1 else text.length
            start until end
        }
    }

    /** Removes trailing whitespace from the given lines only. The number of lines does not change. */
    fun trimTrailingWhitespace(text: String, ranges: Collection<LineRange>): String {
        val normalized = normalize(ranges, lineCount(text))
        if (normalized.isEmpty()) return text
        val lines = text.split('\n')
        return lines.mapIndexed { index, line ->
            if (normalized.any { index in it }) line.trimEnd(' ', '\t', '\u000B', '\u000C', '\r') else line
        }.joinToString("\n")
    }

    /**
     * Ensures that the text ends with exactly one line break (like Spotless' `endWithNewline`), but only if one of
     * the given ranges touches the end of the file (the last line with content or any blank line after it).
     */
    fun ensureFinalNewline(text: String, ranges: Collection<LineRange>): String {
        var lastContent = text.length - 1
        while (lastContent >= 0 && text[lastContent].isWhitespace()) lastContent--
        if (lastContent < 0) return text
        val lineCount = lineCount(text)
        val firstEndLine = lineCount(text.subSequence(0, lastContent + 1)) - 1
        val touchesEnd = normalize(ranges, lineCount).any { it.end > firstEndLine }
        return if (touchesEnd) text.substring(0, lastContent + 1) + "\n" else text
    }

    /**
     * Formats only the given lines:
     * 1. trims trailing whitespace on the changed lines,
     * 2. ensures a final newline if the end of the file changed,
     * 3. lets [formatRegions] format the character regions of the changed lines (e.g. Eclipse JDT with regions),
     * 4. applies [wholeFileSteps] (e.g. import ordering) to the result - they always work on the whole file.
     *
     * Steps 1 and 2 never change the line numbers of the changed lines, so the regions of step 3 are still correct.
     * If [ranges] is empty, the text is returned unchanged.
     */
    fun format(
        text: String,
        ranges: Collection<LineRange>,
        formatRegions: ((String, List<IntRange>) -> String)? = null,
        wholeFileSteps: List<(String) -> String> = emptyList()
    ): String {
        if (normalize(ranges, lineCount(text)).isEmpty()) return text
        var result = trimTrailingWhitespace(text, ranges)
        result = ensureFinalNewline(result, ranges)
        if (formatRegions != null) {
            val regions = toCharRegions(result, ranges).filter { !it.isEmpty() }
            if (regions.isNotEmpty()) result = formatRegions(result, regions)
        }
        for (step in wholeFileSteps) {
            result = step(result)
        }
        return result
    }
}
