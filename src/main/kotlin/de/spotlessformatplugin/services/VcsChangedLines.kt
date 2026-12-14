package de.spotlessformatplugin.services

import com.intellij.codeInsight.actions.VcsFacade
import com.intellij.openapi.diagnostic.ControlFlowException
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiManager
import de.spotlessformatplugin.services.formatters.LineRange
import java.util.concurrent.CancellationException

/**
 * Determines the lines of a document that changed compared to the VCS base revision. Uses the same platform facade
 * as "Reformat Code | Only VCS changed text": the line status tracker of the document (available for files that are
 * open in an editor) or, as a fallback, the before-revision of the file's change.
 */
object VcsChangedLines {
    private val LOG = logger<VcsChangedLines>()

    /**
     * Requires a read action.
     *
     * @return `null` if the changed lines cannot be determined (file not under VCS, unversioned, ignored, or VCS
     * support not available) - the caller should format the whole file; an empty list if the file has no changes
     * compared to the VCS base (or only deleted lines); otherwise the changed lines of [document].
     */
    fun compute(project: Project, file: VirtualFile, document: Document): List<LineRange>? {
        val psiFile = PsiManager.getInstance(project).findFile(file) ?: return null
        return try {
            val facade = VcsFacade.getInstance()
            val info = facade.getChangedRangesInfo(psiFile)
            when {
                info != null -> toLineRanges(document, info.allChangedRanges)
                facade.isChangeNotTrackedForFile(project, psiFile) -> null
                else -> emptyList()
            }
        } catch (e: RuntimeException) {
            if (e is ControlFlowException || e is CancellationException) throw e
            LOG.warn("Could not determine the VCS changes of ${file.path}; formatting the whole file", e)
            null
        }
    }

    internal fun toLineRanges(document: Document, ranges: List<TextRange>): List<LineRange> {
        val length = document.textLength
        return ranges.map { range ->
            val start = document.getLineNumber(range.startOffset.coerceIn(0, length))
            val end = document.getLineNumber(range.endOffset.coerceIn(0, length))
            LineRange(start, maxOf(start, end) + 1)
        }
    }
}
