package de.spotlessformatplugin.settings

import com.intellij.openapi.fileChooser.FileChooserDescriptor
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.SearchableConfigurable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.dsl.builder.COLUMNS_LARGE
import com.intellij.ui.dsl.builder.Cell
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.layout.ComponentPredicate
import com.intellij.ui.layout.or
import com.intellij.ui.layout.selected
import de.spotlessformatplugin.SpotlessBundle.message
import de.spotlessformatplugin.actions.ExportBuildConfigDialog
import de.spotlessformatplugin.services.BuildConfigDetection
import de.spotlessformatplugin.services.BuildConfigDetector
import de.spotlessformatplugin.services.SpotlessPaths
import de.spotlessformatplugin.services.SpotlessStatus
import de.spotlessformatplugin.services.formatters.EclipseFormatter
import de.spotlessformatplugin.services.formatters.GoogleJavaFormatFormatter
import de.spotlessformatplugin.services.formatters.PalantirJavaFormatFormatter
import de.spotlessformatplugin.statusbar.SpotlessStatusBarWidgetFactory
import java.io.File
import javax.swing.DefaultComboBoxModel
import javax.swing.JCheckBox
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JTextField
import javax.swing.event.DocumentEvent

class SpotlessFormatConfigurable(private val project: Project) : SearchableConfigurable {

    companion object {
        const val CONFIGURABLE_ID = "de.spotlessformatplugin.settings.SpotlessFormatConfigurable"
    }

    private val settings = SpotlessFormatSettings.getInstance(project)

    private var configurationModeComboBox: ComboBox<SpotlessFormatSettings.ConfigurationMode>? = null
    private var formatterTypeComboBox: ComboBox<SpotlessFormatSettings.FormatterType>? = null
    private var formatterXmlField: TextFieldWithBrowseButton? = null
    private var formatterProfileComboBox: ComboBox<String>? = null
    private var importOrderField: TextFieldWithBrowseButton? = null
    private var gjfFixImportsCheckBox: JCheckBox? = null
    private var palantirFixImportsCheckBox: JCheckBox? = null
    private var licenseHeaderField: TextFieldWithBrowseButton? = null
    private var spotlessConfigField: TextFieldWithBrowseButton? = null
    private var supportedExtensionsField: JTextField? = null
    private var executeOnSaveCheckBox: JCheckBox? = null
    private var formatOnlyChangedLinesCheckBox: JCheckBox? = null
    private var overrideReformatCheckBox: JCheckBox? = null
    private var useBuildConfigurationCheckBox: JCheckBox? = null
    private var buildConfigurationLabel: JLabel? = null
    private var enableNotificationsCheckBox: JCheckBox? = null
    private var showSuccessNotificationsCheckBox: JCheckBox? = null

    private var isUpdatingFromReset = false
    private var pendingExecuteOnSave: Boolean? = null

    var isExecuteOnSave: Boolean
        get() = executeOnSaveCheckBox?.isSelected ?: pendingExecuteOnSave ?: settings.state.executeOnSave
        set(value) {
            val checkBox = executeOnSaveCheckBox
            if (checkBox != null) {
                checkBox.isSelected = value
            } else {
                pendingExecuteOnSave = value
            }
        }

    override fun getId(): String = CONFIGURABLE_ID

    override fun getDisplayName(): String = message("settings.displayName")

    override fun createComponent(): JComponent {
        val rootPanel = panel {
            row {
                executeOnSaveCheckBox = checkBox(message("settings.execute.on.save"))
                    .comment(message("settings.execute.on.save.comment"))
                    .component
            }

            indent {
                row {
                    formatOnlyChangedLinesCheckBox = checkBox(message("settings.only.changed.lines"))
                        .comment(message("settings.only.changed.lines.comment"))
                        .enabledIf(executeOnSaveCheckBox!!.selected)
                        .component
                }
            }

            row {
                overrideReformatCheckBox = checkBox(message("settings.override.reformat"))
                    .comment(message("settings.override.reformat.comment"))
                    .component
            }

            // The formatter settings are needed as soon as Spotless is used in any way.
            val spotlessUsed: ComponentPredicate =
                executeOnSaveCheckBox!!.selected.or(overrideReformatCheckBox!!.selected)

            row {
                useBuildConfigurationCheckBox = checkBox(message("settings.build.config"))
                    .comment(message("settings.build.config.comment"))
                    .enabledIf(spotlessUsed)
                    .component
            }
            row(message("settings.build.config.detected.label")) {
                buildConfigurationLabel = label("").component
            }.visibleIf(useBuildConfigurationCheckBox!!.selected)
            row {
                button(message("settings.export.button")) { openExportDialog() }
                    .comment(message("settings.export.comment"))
            }

            row(message("settings.mode.label")) {
                configurationModeComboBox = comboBox(SpotlessFormatSettings.ConfigurationMode.entries)
                    .enabledIf(spotlessUsed)
                    .component
            }

            group(message("settings.group.formatter.selection")) {
                row(message("settings.formatter.type.label")) {
                    formatterTypeComboBox = comboBox(SpotlessFormatSettings.FormatterType.entries)
                        .enabledIf(spotlessUsed)
                        .component
                }
            }.visibleIf(createConfigurationModePredicate(SpotlessFormatSettings.ConfigurationMode.FORMATTER))
                .enabledIf(spotlessUsed)

            group(message("settings.group.eclipse")) {
                row(message("settings.eclipse.xml.label")) {
                    formatterXmlField = cell(fileField(
                        FileChooserDescriptorFactory.singleFile()
                            .withExtensionFilter("xml")
                            .withTitle(message("settings.eclipse.xml.chooser.title"))
                    )).comment(message("settings.eclipse.xml.comment"))
                        .validatePath()
                        .enabledIf(spotlessUsed)
                        .component
                }
                row(message("settings.eclipse.profile.label")) {
                    formatterProfileComboBox = comboBox(DefaultComboBoxModel<String>())
                        .comment(message("settings.eclipse.profile.comment"))
                        .enabledIf(spotlessUsed)
                        .component
                }
                row(message("settings.import.order.label")) {
                    importOrderField = cell(fileField(
                        FileChooserDescriptorFactory.singleFile()
                            .withTitle(message("settings.import.order.chooser.title"))
                    )).comment(message("settings.path.comment"))
                        .validatePath()
                        .enabledIf(spotlessUsed)
                        .component
                }
            }.visibleIf(createFormatterTypePredicate(SpotlessFormatSettings.FormatterType.ECLIPSE))
                .enabledIf(spotlessUsed)

            group(message("settings.group.gjf")) {
                row {
                    gjfFixImportsCheckBox = checkBox(message("settings.gjf.fix.imports"))
                        .comment(message("settings.gjf.version.comment", GoogleJavaFormatFormatter.BUNDLED_VERSION))
                        .enabledIf(spotlessUsed)
                        .component
                }
            }.visibleIf(createFormatterTypePredicate(SpotlessFormatSettings.FormatterType.GOOGLE_JAVA_FORMAT))
                .enabledIf(spotlessUsed)

            group(message("settings.group.palantir")) {
                row {
                    palantirFixImportsCheckBox = checkBox(message("settings.palantir.fix.imports"))
                        .comment(message("settings.palantir.version.comment", PalantirJavaFormatFormatter.BUNDLED_VERSION))
                        .enabledIf(spotlessUsed)
                        .component
                }
            }.visibleIf(createFormatterTypePredicate(SpotlessFormatSettings.FormatterType.PALANTIR_JAVA_FORMAT))
                .enabledIf(spotlessUsed)

            group(message("settings.group.generic")) {
                row(message("settings.generic.import.order.label")) {
                    spotlessConfigField = cell(fileField(
                        FileChooserDescriptorFactory.singleFile()
                            .withTitle(message("settings.import.order.chooser.title"))
                    )).comment(message("settings.generic.comment"))
                        .enabledIf(spotlessUsed)
                        .component
                }
            }.visibleIf(createConfigurationModePredicate(SpotlessFormatSettings.ConfigurationMode.SPOTLESS))
                .enabledIf(spotlessUsed)

            row(message("settings.license.header.label")) {
                licenseHeaderField = cell(fileField(
                    FileChooserDescriptorFactory.singleFile()
                        .withTitle(message("settings.license.header.chooser.title"))
                )).comment(message("settings.license.header.comment"))
                    .validatePath()
                    .enabledIf(spotlessUsed)
                    .component
            }

            row(message("settings.extensions.label")) {
                supportedExtensionsField = textField()
                    .comment(message("settings.extensions.comment"))
                    .enabledIf(spotlessUsed)
                    .component
            }

            row {
                enableNotificationsCheckBox = checkBox(message("settings.notifications.errors"))
                    .enabledIf(spotlessUsed)
                    .component
            }
            row {
                showSuccessNotificationsCheckBox = checkBox(message("settings.notifications.success"))
                    .enabledIf(spotlessUsed)
                    .component
            }
        }

        formatterXmlField?.textField?.document?.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) {
                if (!isUpdatingFromReset) {
                    updateProfileComboBox()
                }
            }
        })

        return rootPanel
    }

    /** File path field with a file chooser (stable API instead of the experimental Row.textFieldWithBrowseButton). */
    private fun fileField(descriptor: FileChooserDescriptor): TextFieldWithBrowseButton =
        TextFieldWithBrowseButton().apply {
            textField.columns = COLUMNS_LARGE
            addBrowseFolderListener(project, descriptor)
        }

    private fun Cell<TextFieldWithBrowseButton>.validatePath(): Cell<TextFieldWithBrowseButton> =
        validationOnInput {
            val file = SpotlessPaths.resolve(project, it.text)
            if (file != null && !file.isFile) ValidationInfo(message("settings.validation.file.missing"), it) else null
        }

    private fun updateProfileComboBox(selectedProfile: String? = null) {
        val file = SpotlessPaths.resolve(project, formatterXmlField?.text)
        val profiles = if (file != null && file.isFile) EclipseFormatter.getProfileNames(file) else emptyList()

        val comboBox = formatterProfileComboBox ?: return
        val currentSelected = selectedProfile ?: (comboBox.selectedItem as? String)
        comboBox.removeAllItems()
        for (profile in profiles) {
            comboBox.addItem(profile)
        }

        if (profiles.isNotEmpty()) {
            if (currentSelected != null && profiles.contains(currentSelected)) {
                comboBox.selectedItem = currentSelected
            } else {
                comboBox.selectedIndex = 0
            }
        }
    }

    /** Shows the Spotless configuration detected in the build file of the project root. */
    private fun updateBuildConfigurationLabel() {
        val label = buildConfigurationLabel ?: return
        val basePath = project.basePath
        val detection = if (basePath == null) {
            BuildConfigDetection.NotFound
        } else {
            BuildConfigDetector.detect(File(basePath), File(basePath))
        }
        label.text = "<html>" + describe(detection, basePath) + "</html>"
    }

    private fun describe(detection: BuildConfigDetection, basePath: String?): String {
        fun path(file: File): String = StringUtil.escapeXmlEntities(
            basePath?.let { base -> file.relativeToOrNull(File(base))?.path?.takeIf { it.isNotEmpty() } } ?: file.path
        )
        return when (detection) {
            BuildConfigDetection.NotFound -> message("settings.build.config.not.detected")
            is BuildConfigDetection.Unsupported -> message(
                "settings.build.config.unsupported", path(detection.buildFile), StringUtil.escapeXmlEntities(detection.reason)
            )
            is BuildConfigDetection.Detected -> {
                val config = detection.config
                val lines = mutableListOf(message("settings.build.config.detected", config.formatter.toString(), path(config.buildFile)))
                if (config.formatter == SpotlessFormatSettings.FormatterType.ECLIPSE) {
                    lines += message(
                        "settings.build.config.eclipse.file",
                        config.eclipseConfigFile?.let(::path) ?: message("settings.build.config.eclipse.defaults")
                    )
                }
                config.importOrderFile?.let { lines += message("settings.build.config.import.order.file", path(it)) }
                config.importOrder?.let {
                    lines += message("settings.build.config.import.order", StringUtil.escapeXmlEntities(it.joinToString(", ")))
                }
                if (config.removeUnusedImports) lines += message("settings.build.config.remove.unused.imports")
                if (config.ignoredSteps.isNotEmpty()) {
                    lines += message("settings.build.config.ignored", config.ignoredSteps.joinToString(", "))
                }
                lines.joinToString("<br>")
            }
        }
    }

    private fun createConfigurationModePredicate(mode: SpotlessFormatSettings.ConfigurationMode): ComponentPredicate {
        return object : ComponentPredicate() {
            override fun invoke(): Boolean = configurationModeComboBox?.selectedItem == mode
            override fun addListener(listener: (Boolean) -> Unit) {
                configurationModeComboBox?.addActionListener { listener(invoke()) }
            }
        }
    }

    private fun createFormatterTypePredicate(type: SpotlessFormatSettings.FormatterType): ComponentPredicate {
        return object : ComponentPredicate() {
            override fun invoke(): Boolean =
                configurationModeComboBox?.selectedItem == SpotlessFormatSettings.ConfigurationMode.FORMATTER &&
                        formatterTypeComboBox?.selectedItem == type

            override fun addListener(listener: (Boolean) -> Unit) {
                configurationModeComboBox?.addActionListener { listener(invoke()) }
                formatterTypeComboBox?.addActionListener { listener(invoke()) }
            }
        }
    }

    override fun isModified(): Boolean {
        val state = settings.state
        val currentProfile = formatterProfileComboBox?.selectedItem as? String ?: ""
        val currentExecuteOnSave = executeOnSaveCheckBox?.isSelected ?: pendingExecuteOnSave ?: state.executeOnSave
        return configurationModeComboBox?.selectedItem != state.configurationMode ||
                formatterTypeComboBox?.selectedItem != state.formatterType ||
                formatterXmlField?.text != state.formatterXmlPath ||
                currentProfile != state.formatterProfile ||
                importOrderField?.text != state.importOrderPath ||
                gjfFixImportsCheckBox?.isSelected != state.gjfFixImports ||
                palantirFixImportsCheckBox?.isSelected != state.palantirFixImports ||
                licenseHeaderField?.text != state.licenseHeaderPath ||
                spotlessConfigField?.text != state.spotlessConfigPath ||
                supportedExtensionsField?.text != state.supportedExtensions ||
                currentExecuteOnSave != state.executeOnSave ||
                formatOnlyChangedLinesCheckBox?.isSelected != state.formatOnlyChangedLines ||
                overrideReformatCheckBox?.isSelected != state.overrideReformatAction ||
                useBuildConfigurationCheckBox?.isSelected != state.useBuildConfiguration ||
                enableNotificationsCheckBox?.isSelected != state.enableNotifications ||
                showSuccessNotificationsCheckBox?.isSelected != state.showSuccessNotifications
    }

    /** Exports the settings currently shown (applied or not) to a build file. */
    private fun openExportDialog() {
        val state = settings.state.copy().also { copyUiTo(it) }
        ExportBuildConfigDialog(
            project,
            state,
            enableBuildConfiguration = { useBuildConfigurationCheckBox?.isSelected = true },
            afterInsert = { updateBuildConfigurationLabel() },
            openEditor = false
        ).show()
    }

    override fun apply() {
        copyUiTo(settings.state)
        pendingExecuteOnSave = null
        // Show problems again after the settings changed and show or hide the status bar widget.
        SpotlessStatus.getInstance(project).settingsChanged()
        SpotlessStatusBarWidgetFactory.update(project)
    }

    private fun copyUiTo(state: SpotlessFormatSettings.State) {
        val defaults = SpotlessFormatSettings.State()
        state.configurationMode = configurationModeComboBox?.selectedItem as? SpotlessFormatSettings.ConfigurationMode ?: defaults.configurationMode
        state.formatterType = formatterTypeComboBox?.selectedItem as? SpotlessFormatSettings.FormatterType ?: defaults.formatterType
        state.formatterXmlPath = formatterXmlField?.text ?: defaults.formatterXmlPath
        state.formatterProfile = formatterProfileComboBox?.selectedItem as? String ?: defaults.formatterProfile
        state.importOrderPath = importOrderField?.text ?: defaults.importOrderPath
        state.gjfFixImports = gjfFixImportsCheckBox?.isSelected ?: defaults.gjfFixImports
        state.palantirFixImports = palantirFixImportsCheckBox?.isSelected ?: defaults.palantirFixImports
        state.licenseHeaderPath = licenseHeaderField?.text ?: defaults.licenseHeaderPath
        state.spotlessConfigPath = spotlessConfigField?.text ?: defaults.spotlessConfigPath
        state.supportedExtensions = supportedExtensionsField?.text ?: defaults.supportedExtensions
        state.executeOnSave = executeOnSaveCheckBox?.isSelected ?: pendingExecuteOnSave ?: defaults.executeOnSave
        state.formatOnlyChangedLines = formatOnlyChangedLinesCheckBox?.isSelected ?: defaults.formatOnlyChangedLines
        state.overrideReformatAction = overrideReformatCheckBox?.isSelected ?: defaults.overrideReformatAction
        state.useBuildConfiguration = useBuildConfigurationCheckBox?.isSelected ?: defaults.useBuildConfiguration
        state.enableNotifications = enableNotificationsCheckBox?.isSelected ?: defaults.enableNotifications
        state.showSuccessNotifications = showSuccessNotificationsCheckBox?.isSelected ?: defaults.showSuccessNotifications
    }

    override fun reset() {
        val state = settings.state
        isUpdatingFromReset = true
        try {
            configurationModeComboBox?.selectedItem = state.configurationMode
            formatterTypeComboBox?.selectedItem = state.formatterType
            formatterXmlField?.text = state.formatterXmlPath
            updateProfileComboBox(state.formatterProfile)
            importOrderField?.text = state.importOrderPath
            gjfFixImportsCheckBox?.isSelected = state.gjfFixImports
            palantirFixImportsCheckBox?.isSelected = state.palantirFixImports
            licenseHeaderField?.text = state.licenseHeaderPath
            spotlessConfigField?.text = state.spotlessConfigPath
            supportedExtensionsField?.text = state.supportedExtensions
            executeOnSaveCheckBox?.isSelected = pendingExecuteOnSave ?: state.executeOnSave
            pendingExecuteOnSave = null
            formatOnlyChangedLinesCheckBox?.isSelected = state.formatOnlyChangedLines
            overrideReformatCheckBox?.isSelected = state.overrideReformatAction
            useBuildConfigurationCheckBox?.isSelected = state.useBuildConfiguration
            updateBuildConfigurationLabel()
            enableNotificationsCheckBox?.isSelected = state.enableNotifications
            showSuccessNotificationsCheckBox?.isSelected = state.showSuccessNotifications
        } finally {
            isUpdatingFromReset = false
        }
    }

    override fun disposeUIResources() {
        pendingExecuteOnSave = null
        executeOnSaveCheckBox = null
        formatOnlyChangedLinesCheckBox = null
        configurationModeComboBox = null
        formatterTypeComboBox = null
        formatterXmlField = null
        formatterProfileComboBox = null
        importOrderField = null
        gjfFixImportsCheckBox = null
        palantirFixImportsCheckBox = null
        licenseHeaderField = null
        spotlessConfigField = null
        supportedExtensionsField = null
        overrideReformatCheckBox = null
        useBuildConfigurationCheckBox = null
        buildConfigurationLabel = null
        enableNotificationsCheckBox = null
        showSuccessNotificationsCheckBox = null
    }
}
