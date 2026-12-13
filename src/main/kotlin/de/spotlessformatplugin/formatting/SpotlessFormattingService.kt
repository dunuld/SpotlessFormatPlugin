package de.spotlessformatplugin.formatting

import com.intellij.formatting.FormattingContext
import com.intellij.formatting.service.AsyncDocumentFormattingService
import com.intellij.formatting.service.AsyncFormattingRequest
import com.intellij.formatting.service.FormattingService
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile
import de.spotlessformatplugin.SpotlessBundle
import de.spotlessformatplugin.services.SpotlessNotifier
import de.spotlessformatplugin.services.SpotlessRunner
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Plugs Spotless into IntelliJ's formatting infrastructure (Reformat Code, the "Reformat code" action on save, ...).
 *
 * The service is only used when the "use Spotless for Reformat Code" option is enabled and the file has a supported
 * extension. It formats whole files only: no [FormattingService.Feature]s are declared, so the IDE formatter keeps
 * handling selections/fragments and implicit (ad hoc) formatting, e.g. after refactorings or code completion.
 *
 * The formatting itself runs off the EDT; the platform applies the result to the document (or merges it, if the
 * document was changed in the meantime).
 */
class SpotlessFormattingService : AsyncDocumentFormattingService() {

    override fun getFeatures(): Set<FormattingService.Feature> = emptySet()

    override fun canFormat(file: PsiFile): Boolean {
        val virtualFile = file.virtualFile ?: return false
        val project = file.project
        if (project.isDisposed || !SpotlessFormatSettings.getInstance(project).state.overrideReformatAction) return false
        return runner(project).isSupportedFile(virtualFile)
    }

    override fun createFormattingTask(formattingRequest: AsyncFormattingRequest): FormattingTask? {
        val context = formattingRequest.context
        val project = context.project
        val file = context.virtualFile ?: return null
        val runner = runner(project)
        val snapshot = ReadAction.compute<SpotlessRunner.Snapshot?, RuntimeException> { runner.createSnapshot(file) }
            ?: return null

        return object : FormattingTask {
            private val cancelled = AtomicBoolean(false)

            override fun run() {
                if (cancelled.get()) return
                try {
                    val formatted = runner.computeFormattedText(snapshot)
                    // A null result means the formatter failed or was misconfigured; it has already notified the user.
                    formattingRequest.onTextReady(formatted?.takeUnless { it == snapshot.text })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LOG.warn("Spotless formatting of ${file.path} failed", e)
                    formattingRequest.onError(
                        SpotlessBundle.message("notification.title.formatting.failed"),
                        SpotlessBundle.message("notification.formatting.failed", file.name, e.message ?: e.javaClass.simpleName)
                    )
                }
            }

            override fun cancel(): Boolean {
                cancelled.set(true)
                return true
            }

            override fun isRunUnderProgress(): Boolean = true
        }
    }

    /** The document is formatted in memory, so there is no need to save it first (the platform default). */
    override fun prepareForFormatting(document: Document, formattingContext: FormattingContext) = Unit

    override fun getNotificationGroupId(): String = SpotlessNotifier.GROUP_ID

    override fun getName(): String = SpotlessBundle.message("formatting.service.name")

    private fun runner(project: Project): SpotlessRunner = project.getService(SpotlessRunner::class.java)

    companion object {
        private val LOG = logger<SpotlessFormattingService>()
    }
}
