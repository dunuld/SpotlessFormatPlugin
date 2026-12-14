package de.spotlessformatplugin.checkin

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.vcs.CheckinProjectPanel
import com.intellij.openapi.vcs.changes.CommitContext
import com.intellij.openapi.vcs.changes.ui.BooleanCommitOption
import com.intellij.openapi.vcs.checkin.CheckinHandler
import com.intellij.openapi.vcs.checkin.CheckinHandlerFactory
import com.intellij.openapi.vcs.checkin.CommitCheck
import com.intellij.openapi.vcs.checkin.CommitInfo
import com.intellij.openapi.vcs.checkin.CommitProblem
import com.intellij.openapi.vcs.checkin.CommitProblemWithDetails
import com.intellij.openapi.vcs.checkin.committedVirtualFiles
import com.intellij.openapi.vcs.ui.RefreshableOnComponent
import com.intellij.openapi.vfs.VirtualFile
import de.spotlessformatplugin.SpotlessBundle
import de.spotlessformatplugin.services.SpotlessFormatCheck
import de.spotlessformatplugin.services.SpotlessRunner
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SpotlessCheckinHandlerFactory : CheckinHandlerFactory() {
    override fun createHandler(panel: CheckinProjectPanel, commitContext: CommitContext): CheckinHandler =
        SpotlessCheckinHandler(panel.project)
}

/**
 * Commit check "Check Spotless formatting": reports committed files that are not formatted according to the
 * Spotless settings, without modifying them. The problem offers to format the reported files.
 */
class SpotlessCheckinHandler(private val project: Project) : CheckinHandler(), CommitCheck {

    private val settings: SpotlessFormatSettings.State
        get() = SpotlessFormatSettings.getInstance(project).state

    override fun getBeforeCheckinConfigurationPanel(): RefreshableOnComponent =
        BooleanCommitOption.create(
            project,
            this,
            false,
            SpotlessBundle.message("checkin.option.check.formatting"),
            { settings.checkFormattingBeforeCommit },
            { settings.checkFormattingBeforeCommit = it }
        )

    /** Runs after the modifying checks (e.g. Reformat code), so it sees the content that is actually committed. */
    override fun getExecutionOrder(): CommitCheck.ExecutionOrder = CommitCheck.ExecutionOrder.LATE

    override fun isEnabled(): Boolean = settings.checkFormattingBeforeCommit

    override suspend fun runCheck(commitInfo: CommitInfo): CommitProblem? = check(commitInfo.committedVirtualFiles)

    internal suspend fun check(files: List<VirtualFile>): SpotlessFormatCommitProblem? {
        val result = withContext(Dispatchers.Default) { SpotlessFormatCheck.check(project, files) }
        return result.unformatted.takeIf { it.isNotEmpty() }?.let(::SpotlessFormatCommitProblem)
    }
}

class SpotlessFormatCommitProblem(val files: List<VirtualFile>) : CommitProblemWithDetails {

    override val text: String
        get() = SpotlessBundle.message("checkin.problem.text", files.size, fileNames())

    override val showDetailsLink: String
        get() = SpotlessBundle.message("checkin.problem.format")

    override val showDetailsAction: String
        get() = SpotlessBundle.message("checkin.problem.format")

    /** Formats the reported files (in the modal commit dialog this closes the dialog). */
    override fun showDetails(project: Project) {
        project.service<SpotlessRunner>().formatFiles(files.filter { it.isValid })
    }

    private fun fileNames(): String {
        val names = files.take(MAX_LISTED_FILES).joinToString(", ") { it.name }
        val more = files.size - MAX_LISTED_FILES
        return if (more > 0) SpotlessBundle.message("checkin.problem.more", names, more) else names
    }

    private companion object {
        const val MAX_LISTED_FILES = 5
    }
}
