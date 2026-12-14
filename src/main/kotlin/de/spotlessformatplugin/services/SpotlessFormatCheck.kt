package de.spotlessformatplugin.services

import com.intellij.openapi.application.readAction
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.VirtualFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible

/**
 * Checks whether files are formatted according to the Spotless settings, like `spotlessCheck` does in the build.
 * Runs the configured formatter on a snapshot of each document and compares the result with the current text.
 * Files and documents are never modified, and formatter problems are logged instead of shown as notifications.
 */
object SpotlessFormatCheck {

    private val LOG = logger<SpotlessFormatCheck>()

    class Result(
        /** Files whose content differs from the formatter output. */
        val unformatted: List<VirtualFile>,
        /** Files that could not be checked because the formatter failed or skipped them. */
        val failed: List<VirtualFile>
    )

    /** `true` if [formatted] (the formatter output) equals the document [text], ignoring line separator style. */
    fun isFormatted(text: CharSequence, formatted: String): Boolean =
        StringUtil.equals(StringUtil.convertLineSeparators(text.toString()), StringUtil.convertLineSeparators(formatted))

    /** Checks the supported files of this project among [files]. Must not be called on the EDT. */
    suspend fun check(project: Project, files: Collection<VirtualFile>): Result {
        val runner = project.service<SpotlessRunner>()
        val unformatted = mutableListOf<VirtualFile>()
        val failed = mutableListOf<VirtualFile>()
        for (file in files.distinct()) {
            currentCoroutineContext().ensureActive()
            val snapshot = readAction {
                if (runner.isEligibleForSave(file)) runner.createSnapshot(file) else null
            } ?: continue
            val formatted = runInterruptible(Dispatchers.IO) {
                SpotlessNotifier.quietly { runner.computeFormattedText(snapshot) }
            }
            when {
                formatted == null -> {
                    LOG.info("Spotless could not check ${file.path}")
                    failed += file
                }
                !isFormatted(snapshot.text, formatted) -> unformatted += file
            }
        }
        return Result(unformatted, failed)
    }
}
