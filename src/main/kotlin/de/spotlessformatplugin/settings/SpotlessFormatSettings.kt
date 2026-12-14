package de.spotlessformatplugin.settings

import com.intellij.openapi.components.*
import com.intellij.openapi.project.Project
import com.intellij.util.xmlb.XmlSerializerUtil
import com.intellij.util.xmlb.annotations.Transient
import de.spotlessformatplugin.SpotlessBundle

@Service(Service.Level.PROJECT)
@State(
    name = "SpotlessFormatSettings",
    storages = [Storage("spotless-format-settings.xml")]
)
class SpotlessFormatSettings : PersistentStateComponent<SpotlessFormatSettings.State> {

    enum class ConfigurationMode {
        FORMATTER,

        /** Generic Spotless steps (trailing whitespace, final newline, optional import order). */
        SPOTLESS;

        override fun toString(): String = when (this) {
            FORMATTER -> SpotlessBundle.message("settings.mode.formatter")
            SPOTLESS -> SpotlessBundle.message("settings.mode.generic")
        }
    }

    enum class FormatterType {
        ECLIPSE,
        GOOGLE_JAVA_FORMAT,
        PALANTIR_JAVA_FORMAT;

        override fun toString(): String = when (this) {
            ECLIPSE -> SpotlessBundle.message("settings.formatter.eclipse")
            GOOGLE_JAVA_FORMAT -> SpotlessBundle.message("settings.formatter.gjf")
            PALANTIR_JAVA_FORMAT -> SpotlessBundle.message("settings.formatter.palantir")
        }
    }

    class State {
        var configurationMode: ConfigurationMode = ConfigurationMode.FORMATTER
        var formatterType: FormatterType = FormatterType.ECLIPSE
        var formatterXmlPath: String = ""
        var formatterProfile: String = ""
        var importOrderPath: String = ""

        /** Remove unused imports and sort imports when using Google Java Format (the google-java-format CLI default). */
        var gjfFixImports: Boolean = true

        /** Remove unused imports and sort imports when using palantir-java-format. */
        var palantirFixImports: Boolean = true

        /**
         * Optional license header file applied to Java files in every mode (Spotless `licenseHeaderFile`). Resolved
         * against the project root like the other paths; blank means no license header step.
         */
        var licenseHeaderPath: String = ""
        var executeOnSave: Boolean = false

        /**
         * On save, only format the lines changed compared to the VCS base revision. Files that are not under VCS are
         * formatted completely.
         */
        var formatOnlyChangedLines: Boolean = false
        var overrideReformatAction: Boolean = false

        /** Commit check: report changed files that are not formatted (toggled in the commit dialog). */
        var checkFormattingBeforeCommit: Boolean = false
        var supportedExtensions: String = DEFAULT_SUPPORTED_EXTENSIONS

        @get:Transient
        var useSpotlessConfig: Boolean
            get() = configurationMode == ConfigurationMode.SPOTLESS
            set(value) {
                configurationMode = if (value) ConfigurationMode.SPOTLESS else ConfigurationMode.FORMATTER
            }

        /**
         * Import order file used by the generic Spotless steps mode. Relative paths are searched upwards from the
         * formatted file (up to the project root). The field name is kept for compatibility with stored settings.
         */
        var spotlessConfigPath: String = ""

        /**
         * Detect the Spotless Java configuration from `pom.xml` / `build.gradle(.kts)` and use it instead of the
         * formatter settings above. The IDE settings remain the fallback if nothing (supported) is detected.
         */
        var useBuildConfiguration: Boolean = false

        /** Runtime only: the effective settings were derived from a build file (see BuildConfigDetector). */
        @get:Transient
        var fromBuildConfiguration: Boolean = false

        /** Runtime only: import order given inline in the build file (`importOrder("java", "javax")`). */
        @get:Transient
        var inlineImportOrder: List<String>? = null

        /** Show error and warning notifications. */
        var enableNotifications: Boolean = true

        /** Show a notification after every successful formatting run. */
        var showSuccessNotifications: Boolean = false

        fun supportedExtensionList(): List<String> = parseExtensions(supportedExtensions)

        fun isSupportedExtension(extension: String?): Boolean =
            extension != null && supportedExtensionList().any { it.equals(extension, ignoreCase = true) }

        fun copy(): State = State().also { XmlSerializerUtil.copyBean(this, it) }
    }

    private var myState = State()

    override fun getState(): State = myState

    override fun loadState(state: State) {
        myState = state
    }

    companion object {
        const val DEFAULT_SUPPORTED_EXTENSIONS = "java,xml"

        fun getInstance(project: Project): SpotlessFormatSettings = project.getService(SpotlessFormatSettings::class.java)

        fun parseExtensions(value: String): List<String> =
            value.split(',').map { it.trim().removePrefix(".") }.filter { it.isNotEmpty() }
    }
}
