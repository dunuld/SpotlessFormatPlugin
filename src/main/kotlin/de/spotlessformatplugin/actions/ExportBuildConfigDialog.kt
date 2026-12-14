package de.spotlessformatplugin.actions

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.SimpleListCellRenderer
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBRadioButton
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.Align
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.layout.selected
import de.spotlessformatplugin.SpotlessBundle.message
import de.spotlessformatplugin.services.BuildConfigDetection
import de.spotlessformatplugin.services.BuildConfigDetector
import de.spotlessformatplugin.services.BuildConfigExporter
import de.spotlessformatplugin.services.BuildTarget
import de.spotlessformatplugin.services.ExportOptions
import de.spotlessformatplugin.services.ExportSettings
import de.spotlessformatplugin.services.InsertResult
import de.spotlessformatplugin.services.SpotlessNotifier
import de.spotlessformatplugin.services.formatters.GoogleJavaFormatFormatter
import de.spotlessformatplugin.services.formatters.PalantirJavaFormatFormatter
import de.spotlessformatplugin.settings.SpotlessFormatSettings
import org.jetbrains.annotations.TestOnly
import java.awt.Font
import java.awt.datatransfer.StringSelection
import java.io.File
import java.io.IOException
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.event.DocumentEvent

/**
 * Shows the Spotless configuration that is equivalent to the plugin settings for a build file of the project root
 * and inserts it into the build file or copies it to the clipboard.
 *
 * @param state the plugin settings to export
 * @param enableBuildConfiguration called after inserting if the user wants the plugin to read the build file
 * @param afterInsert called after the build file was changed
 * @param openEditor open the changed build file in an editor
 */
class ExportBuildConfigDialog(
    private val project: Project,
    state: SpotlessFormatSettings.State,
    private val enableBuildConfiguration: () -> Unit,
    private val afterInsert: () -> Unit = {},
    private val openEditor: Boolean = true
) : DialogWrapper(project, true) {

    /** A build file of the project root; [existing] is set if it already references Spotless. */
    private class TargetInfo(val file: File?, val text: String?, val existing: String?)

    private val projectDir: File? = project.basePath?.let(::File)
    private val baseSettings: ExportSettings =
        BuildConfigExporter.settingsFrom(
            state,
            project.basePath,
            GoogleJavaFormatFormatter.BUNDLED_VERSION,
            PalantirJavaFormatFormatter.BUNDLED_VERSION
        )
    private val targets: Map<BuildTarget, TargetInfo> = BuildTarget.entries.associateWith(::targetInfo)

    /** Where the single-profile copy of the Eclipse formatter XML is written. */
    private val singleProfileFile: File? = baseSettings.eclipseConfigFile?.let { xml ->
        baseSettings.eclipseProfile?.takeIf { baseSettings.hasMultipleProfiles }
            ?.let { File(xml.parentFile, BuildConfigExporter.singleProfileFileName(xml, it)) }
    }

    private lateinit var targetComboBox: ComboBox<BuildTarget>
    private lateinit var targetFileLabel: JLabel
    private lateinit var ratchetCheckBox: JBCheckBox
    private lateinit var ratchetField: JBTextField
    private var singleProfileCheckBox: JBCheckBox? = null
    private lateinit var warningsLabel: JLabel
    private lateinit var previewArea: JBTextArea
    private lateinit var insertRadioButton: JBRadioButton
    private lateinit var clipboardRadioButton: JBRadioButton
    private lateinit var enableBuildConfigurationCheckBox: JBCheckBox

    /** The radio buttons for inserting into the build file and copying to the clipboard. */
    @get:TestOnly
    internal val modeRadioButtons: List<JBRadioButton>
        get() = listOf(insertRadioButton, clipboardRadioButton)

    init {
        title = message("export.dialog.title")
        setOKButtonText(message("export.dialog.ok"))
        init()
    }

    private fun targetInfo(target: BuildTarget): TargetInfo {
        val file = projectDir?.let { File(it, target.fileName) }?.takeIf { it.isFile } ?: return TargetInfo(null, null, null)
        val text = readText(file)
        val existing = when (val detection = BuildConfigDetector.detectInBuildFile(file, projectDir)) {
            BuildConfigDetection.NotFound -> null
            is BuildConfigDetection.Detected -> message("export.existing.detected")
            is BuildConfigDetection.Unsupported -> detection.reason
        }
        return TargetInfo(file, text, existing)
    }

    /** The build file content, including unsaved changes of an open editor. */
    private fun readText(file: File): String? {
        val virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(file) ?: return null
        return ApplicationManager.getApplication().runReadAction<String?> { FileDocumentManager.getInstance().getDocument(virtualFile)?.text }
    }

    private fun targetLabel(target: BuildTarget): String = when (target) {
        BuildTarget.GRADLE_KOTLIN -> message("export.target.gradle.kotlin")
        BuildTarget.GRADLE_GROOVY -> message("export.target.gradle.groovy")
        BuildTarget.MAVEN -> message("export.target.maven")
    }

    override fun createCenterPanel(): JComponent {
        val panel = panel {
            row(message("export.target.label")) {
                targetComboBox = comboBox(
                    BuildTarget.entries,
                    SimpleListCellRenderer.create<BuildTarget?>("") { target -> target?.let(::targetLabel).orEmpty() }
                ).component
            }
            row(message("export.file.label")) {
                targetFileLabel = label("").component
            }
            row {
                ratchetCheckBox = checkBox(message("export.ratchet")).component
                ratchetField = textField()
                    .enabledIf(ratchetCheckBox.selected)
                    .component
            }.rowComment(message("export.ratchet.comment"))
            if (singleProfileFile != null) {
                row {
                    singleProfileCheckBox = checkBox(message("export.single.profile", singleProfileFile.name))
                        .comment(message("export.single.profile.comment"))
                        .component
                }
            }
            row {
                warningsLabel = label("").component
            }
            row {
                previewArea = JBTextArea(18, 90).apply {
                    isEditable = false
                    font = Font(Font.MONOSPACED, Font.PLAIN, font.size)
                }
                cell(JBScrollPane(previewArea)).align(Align.FILL)
            }.resizableRow()
            // Radio buttons must be created inside buttonsGroup; the Kotlin UI DSL throws otherwise.
            buttonsGroup {
                row {
                    insertRadioButton = radioButton(message("export.mode.insert")).component
                }
                row {
                    clipboardRadioButton = radioButton(message("export.mode.clipboard")).component
                }
            }
            row {
                enableBuildConfigurationCheckBox = checkBox(message("export.enable.build.config"))
                    .comment(message("export.enable.build.config.comment"))
                    .enabledIf(insertRadioButton.selected)
                    .component
            }.visible(baseSettings.formatter != null)
        }

        ratchetField.text = BuildConfigExporter.DEFAULT_RATCHET_FROM
        enableBuildConfigurationCheckBox.isSelected = baseSettings.formatter != null && !baseSettings.hasMultipleProfiles
        singleProfileCheckBox?.isSelected = true

        val defaultTarget = BuildTarget.entries.firstOrNull { targets.getValue(it).let { info -> info.file != null && info.existing == null } }
            ?: BuildTarget.entries.firstOrNull { targets.getValue(it).file != null }
            ?: BuildTarget.GRADLE_KOTLIN
        targetComboBox.selectedItem = defaultTarget
        selectDefaultMode()

        targetComboBox.addActionListener {
            selectDefaultMode()
            refresh()
        }
        ratchetCheckBox.addActionListener { refresh() }
        singleProfileCheckBox?.addActionListener { refresh() }
        insertRadioButton.addActionListener { refresh() }
        clipboardRadioButton.addActionListener { refresh() }
        ratchetField.document.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = refresh()
        })
        refresh()
        return panel
    }

    private fun selectedTarget(): BuildTarget = targetComboBox.selectedItem as? BuildTarget ?: BuildTarget.GRADLE_KOTLIN

    private fun canInsert(target: BuildTarget): Boolean = targets.getValue(target).let { it.file != null && it.existing == null }

    private fun selectDefaultMode() {
        val canInsert = canInsert(selectedTarget())
        insertRadioButton.isEnabled = canInsert
        if (canInsert) insertRadioButton.isSelected = true else clipboardRadioButton.isSelected = true
    }

    private fun buildDir(target: BuildTarget): File =
        targets.getValue(target).file?.parentFile ?: projectDir ?: File(".").absoluteFile

    private fun exportSettings(): ExportSettings {
        val copy = singleProfileFile
        return if (copy != null && singleProfileCheckBox?.isSelected == true) baseSettings.withSingleProfileFile(copy) else baseSettings
    }

    private fun exportOptions(): ExportOptions =
        ExportOptions(ratchetFrom = ratchetField.text.trim().takeIf { ratchetCheckBox.isSelected && it.isNotEmpty() })

    private fun refresh() {
        val target = selectedTarget()
        val info = targets.getValue(target)
        val settings = exportSettings()
        val options = exportOptions()

        previewArea.text = BuildConfigExporter.generate(target, settings, buildDir(target), options)
        previewArea.caretPosition = 0
        targetFileLabel.text = info.file?.let { file ->
            projectDir?.let { file.relativeToOrNull(it)?.path } ?: file.path
        } ?: message("export.file.missing", target.fileName)

        val warnings = mutableListOf<String>()
        when {
            info.file == null -> warnings += message("export.warning.no.build.file", target.fileName)
            info.existing != null -> warnings += message("export.warning.existing", target.fileName, info.existing)
            target.isGradle && info.text != null -> {
                val result = BuildConfigExporter.insert(target, info.text, settings, buildDir(target), options)
                if (result is InsertResult.Inserted && !result.pluginAdded) {
                    warnings += message("export.warning.no.plugins.block", BuildConfigExporter.gradlePluginLine(target == BuildTarget.GRADLE_KOTLIN))
                }
            }
        }
        if (settings.hasMultipleProfiles) {
            warnings += message("export.warning.profiles", settings.eclipseProfiles.size, settings.eclipseProfile.orEmpty())
        }
        if (settings.eclipseWithoutConfigFile) warnings += message("export.warning.eclipse.defaults")
        if (settings.missingFiles.isNotEmpty()) {
            warnings += message("export.warning.missing.files", settings.missingFiles.joinToString(", "))
        }
        if (settings.formatter == null) warnings += message("export.warning.generic")
        if (target.isGradle && options.ratchetFrom == null) warnings += message("export.warning.check.task")

        warningsLabel.text = if (warnings.isEmpty()) "" else
            "<html>" + warnings.joinToString("<br>") { "• " + StringUtil.escapeXmlEntities(it) } + "</html>"
    }

    override fun doValidate(): ValidationInfo? =
        if (ratchetCheckBox.isSelected && ratchetField.text.isBlank()) ValidationInfo(message("export.ratchet.empty"), ratchetField) else null

    override fun doOKAction() {
        val target = selectedTarget()
        val settings = exportSettings()
        val options = exportOptions()

        val profileCopy = singleProfileFile?.takeIf { singleProfileCheckBox?.isSelected == true }?.let { copy ->
            try {
                copy to BuildConfigExporter.singleProfileXml(baseSettings.eclipseConfigFile!!, baseSettings.eclipseProfile!!)
            } catch (e: Exception) {
                showError(message("export.error.single.profile", e.message ?: e.javaClass.simpleName))
                return
            }
        }
        val profileCopyDir = profileCopy?.first?.let { file ->
            LocalFileSystem.getInstance().refreshAndFindFileByIoFile(file.parentFile)
                ?: return showError(message("export.error.write", file.parent))
        }

        if (!(insertRadioButton.isSelected && canInsert(target))) {
            if (!runWriteCommand { writeProfileCopy(profileCopyDir, profileCopy) }) return
            CopyPasteManager.getInstance().setContents(StringSelection(previewArea.text))
            super.doOKAction()
            notifyInfo(message("export.done.clipboard"))
            return
        }

        val buildFile = targets.getValue(target).file!!
        val virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(buildFile)
        val document = virtualFile?.let { ApplicationManager.getApplication().runReadAction<Document?> { FileDocumentManager.getInstance().getDocument(it) } }
        if (virtualFile == null || document == null || !document.isWritable) {
            return showError(message("export.error.write", buildFile.path))
        }
        val text = ApplicationManager.getApplication().runReadAction<String> { document.text }
        val result = when (val insert = BuildConfigExporter.insert(target, text, settings, buildDir(target), options)) {
            is InsertResult.Inserted -> insert
            InsertResult.AlreadyConfigured -> return showError(message("export.warning.existing", buildFile.name, message("export.existing.detected")))
            is InsertResult.Failed -> return showError(message("export.error.insert", buildFile.name, insert.reason))
        }

        val written = runWriteCommand {
            writeProfileCopy(profileCopyDir, profileCopy)
            result.edits.sortedByDescending { it.start }.forEach { document.replaceString(it.start, it.end, it.text) }
        }
        if (!written) return
        FileDocumentManager.getInstance().saveDocument(document)

        if (enableBuildConfigurationCheckBox.isSelected && settings.formatter != null) enableBuildConfiguration()
        afterInsert()
        super.doOKAction()

        if (openEditor) FileEditorManager.getInstance(project).openFile(virtualFile, true)
        val done = message("export.done.inserted", buildFile.name)
        notifyInfo(if (result.pluginAdded) done else done + " " + message("export.done.plugin.missing"))
    }

    private fun writeProfileCopy(dir: com.intellij.openapi.vfs.VirtualFile?, copy: Pair<File, String>?) {
        if (dir == null || copy == null) return
        val name = copy.first.name
        val virtualFile = dir.findChild(name) ?: dir.createChildData(this, name)
        VfsUtil.saveText(virtualFile, copy.second)
    }

    /** Runs [action] as an undoable command; returns `false` (after showing an error) if writing failed. */
    private fun runWriteCommand(action: () -> Unit): Boolean {
        var error: IOException? = null
        WriteCommandAction.runWriteCommandAction(project, message("export.command.name"), null, Runnable {
            try {
                action()
            } catch (e: IOException) {
                error = e
            }
        })
        val failure = error ?: return true
        showError(message("export.error.io", failure.message ?: failure.javaClass.simpleName))
        return false
    }

    private fun showError(text: String) {
        Messages.showErrorDialog(contentPanel, text, message("export.dialog.title"))
    }

    private fun notifyInfo(text: String) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup(SpotlessNotifier.GROUP_ID)
            .createNotification(message("export.notification.title"), text, NotificationType.INFORMATION)
            .notify(project)
    }
}
