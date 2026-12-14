<p>
  <img src=".github/images/SpotlessFormatPlugin_1280x640.png" alt="SpotlessFormatPlugin Banner" width="600"/>
</p>

<p>
  <a href="https://plugins.jetbrains.com/plugin/34407-spotless-formatter"><img src="https://img.shields.io/jetbrains/plugin/v/34407" alt="Version"/></a>
  <a href="https://github.com/dunuld/SpotlessFormatPlugin/actions/workflows/gradle.yml"><img src="https://github.com/dunuld/SpotlessFormatPlugin/actions/workflows/gradle.yml/badge.svg" alt="Build Status"/></a>
  <a href="https://github.com/dunuld/SpotlessFormatPlugin/actions/workflows/qodana_code_quality.yml"><img src="https://github.com/dunuld/SpotlessFormatPlugin/actions/workflows/qodana_code_quality.yml/badge.svg" alt="Qodana Code Quality"/></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache_2.0-blue.svg" alt="License"/></a>
</p>

# Spotless Formatter Plugin for IntelliJ IDEA

**SpotlessFormatPlugin** brings [Spotless](https://github.com/diffplug/spotless)-style formatting directly into IntelliJ IDEA. It helps teams enforce consistent formatting with **Eclipse XML formatters**, **Google Java Format**, **Palantir Java Format**, or the **generic Spotless steps** (trailing whitespace, final newline, import order), plus an optional **license header**.

> ℹ️ The plugin runs the formatters itself and never executes your build. Optionally, it can **read** the Spotless Java configuration from `pom.xml` / `build.gradle(.kts)` (simple, literal configurations only, see [Configuration from the build file](#3-configuration-from-the-build-file)).

---

## ✨ Features

- 🛠️ **Multiple Formatter Engines**:
  - **Eclipse Formatter**: Formats Java files using shared Eclipse JDT formatter XML profiles and `.importorder` files with the embedded Eclipse JDT core formatter. Named profiles in the XML file are detected automatically. The Java source level is taken from the file's module. Other file types only get trailing-whitespace and final-newline fixes.
  - **Google Java Format**: Formats Java files according to the Google Java Style Guide using the bundled google-java-format. Optionally removes unused imports and sorts imports, like the google-java-format CLI does by default.
  - **Palantir Java Format**: Formats Java files in the Palantir style (a google-java-format variant with 4-space indentation and 120 columns) using the bundled palantir-java-format. Optionally removes unused imports and sorts imports.
  - **Generic Spotless Steps**: Trims trailing whitespace, ensures a final newline and, for Java files, applies an optional import order file.
- 📜 **License Header**: Optionally applies a license header file to Java files in every mode, using Spotless' license header step (`$YEAR` is replaced by the current year, existing years are kept).
- 🏗️ **Configuration from the Build File** *(optional)*: Detects the Spotless Java configuration (`eclipse` / `googleJavaFormat`, import order, `removeUnusedImports`) from the `spotless-maven-plugin` in `pom.xml` or a literal `spotless { java { ... } }` block in `build.gradle(.kts)`, so formatter files do not have to be configured twice.
- 📤 **Export to the Build File**: Generates the Spotless configuration that matches the plugin settings for `build.gradle.kts`, `build.gradle` or `pom.xml` (optionally with `ratchetFrom`) and inserts it into the build file or copies it to the clipboard, so that CI can enforce the same formatting with `spotlessCheck`.
- 🔍 **Hierarchical Import Order Lookup**: In the generic mode, a relative import order path is searched upwards from the formatted file, up to the project root. This works well for multi-module projects.
- 💾 **Actions on Save**: Formats files when you save them explicitly, integrated in **Settings > Tools > Actions on Save**. Formatting runs in the background, only for files of the current project, and the formatted content is what gets saved.
- ⌨️ **Reformat Code Integration**: Optionally registers Spotless as a formatting service for IntelliJ's **Reformat Code** (`Cmd+Alt+L` on macOS / `Ctrl+Alt+L` on Windows/Linux), using the official IntelliJ formatting API instead of replacing the action. Whole files with a configured extension are formatted with Spotless - also when reformatting directories or multiple files. Selections, other files and automatic formatting (e.g. after refactorings) keep using the IDE formatter.
- ✅ **Commit Check**: Like `spotlessCheck` in the build, the **Check Spotless formatting** option in the commit dialog reports committed files that are not formatted according to the plugin settings. Files are not modified by the check; the reported problem offers **Format with Spotless**.
- ✍️ **Safe Editing**: Only changed lines are replaced, so the caret, folding and undo history are preserved. If you keep typing while a slow formatter runs, the result is discarded instead of overwriting your changes.
- ⚙️ **Configurable File Extensions**: Define the comma-separated file extensions that are formatted (default: `java,xml`).
- 📁 **Per-Project, Shareable Configuration**: Settings are saved per project (`.idea/spotless-format-settings.xml`). Relative paths and `$PROJECT_DIR$` are resolved against the project root, so the settings work on every machine.
- 🚨 **Validation & Notifications**: Live validation in the settings UI. Error notifications are on by default, but the same problem is shown only once until a file was formatted successfully, the settings changed or 10 minutes passed. Success notifications are optional.
- 📊 **Status Bar Widget**: While Spotless is used (on save or for Reformat Code), the status bar shows `Spotless: OK`, `Spotless: warning` or `Spotless: error` with the last problem as tooltip. Click it to open the plugin settings.

---

## 📋 Requirements

- **IntelliJ IDEA**: 2026.1 (build 261) or newer. Compatibility with newer IDE versions is checked by the IntelliJ Plugin Verifier in CI.
- **JDK** *(development only)*: 25. The IDE itself runs on its bundled JetBrains Runtime.
- **Operating System**: macOS, Linux, or Windows.

---

## 🚀 Installation

### From JetBrains Marketplace
1. In IntelliJ IDEA, open **Settings** (`Cmd+,` on macOS / `Ctrl+Alt+S` on Windows & Linux) > **Plugins**.
2. Select the **Marketplace** tab and search for **Spotless Formatter**.
3. Click **Install** and restart the IDE if prompted.

### From Pre-built Plugin ZIP
1. Download the latest release `.zip` from the [Releases](https://github.com/dunuld/SpotlessFormatPlugin/releases) page.
2. Open **Settings** > **Plugins**.
3. Click the gear icon (⚙️) and choose **Install Plugin from Disk...**.
4. Select the downloaded ZIP file and restart the IDE.

### From Source
1. Clone the repository:
   ```bash
   git clone https://github.com/dunuld/SpotlessFormatPlugin.git
   ```
2. Open the project in IntelliJ IDEA.
3. Gradle will sync automatically and download required dependencies.

---

## ⚙️ Configuration

Open **Settings** (`Cmd+,` / `Ctrl+Alt+S`) > **Spotless Formatter** (or search for *"Spotless Formatter"*).

```
Spotless Formatter Settings
├── [x] Execute Spotless on save for changed files
│   └── [ ] Only format lines changed in VCS
├── [ ] Use Spotless when running IntelliJ's reformat code action
├── [ ] Use Spotless configuration from build file (pom.xml / build.gradle)
│   └── Detected: Eclipse from pom.xml, Formatter XML: config/eclipse.xml, ...
├── [Export to Build File…]
├── Mode: [ Formatter | Generic Spotless steps ]
│
├── (Mode: Formatter)
│   ├── Formatter Selection:
│   │   └── Formatter type: [ Eclipse | Google Java Format | Palantir Java Format ]
│   ├── Eclipse:
│   │   ├── Formatter XML: (path to eclipse-formatter.xml)
│   │   ├── Formatter profile: [ Default | CustomProfile ]
│   │   └── Import order file: (path to custom.importorder)
│   ├── Google Java Format:
│   │   └── [x] Remove unused imports and sort imports
│   └── Palantir Java Format:
│       └── [x] Remove unused imports and sort imports
│
├── (Mode: Generic Spotless steps)
│   └── Import order file: (optional, e.g. config/java.importorder)
│
├── License header file: (optional, e.g. config/license-header.txt)
├── Supported extensions: java,xml
├── [x] Show error notifications
└── [ ] Show a notification after each successful formatting
```

All paths can be absolute, relative to the project root, or use `$PROJECT_DIR$`.

### 1. General Controls
- **Execute Spotless on save for changed files**: When enabled, project files matching the supported extensions are formatted when you save them explicitly (for example with `Cmd+S` / `Ctrl+S`).
  > 💡 **Actions on Save**: You can also toggle this option directly under **Settings > Tools > Actions on Save > "Format changed files with Spotless"**.
- **Only format lines changed in VCS** (off by default): On save, only the lines that differ from the VCS base revision (the lines marked in the gutter) are formatted, so unrelated code in legacy files stays untouched.
  - **Eclipse**: the Eclipse JDT formatter only formats the regions of the changed lines. Their indentation follows the surrounding (unchanged) code; trailing whitespace directly before a changed line is removed as well.
  - **Google / Palantir Java Format**: the formatter only formats the character ranges of the changed lines (it may still re-indent surrounding lines of the enclosing block).
  - **Generic steps**: trailing whitespace is only trimmed on changed lines; the final newline is only fixed if the end of the file changed.
  - Import ordering (import order file) and removing unused imports / sorting imports (Google / Palantir Java Format) always apply to the **whole file**, because the import block cannot be sorted partially.
  - Files that are not under VCS, unversioned or ignored are formatted completely. Versioned files without changes (or with only deleted lines) are not formatted.
  - The changed lines come from IntelliJ's line status tracker (files open in an editor) or the VCS base revision. The option only affects *Actions on Save*, not Reformat Code or the commit check.
- **Use Spotless when running IntelliJ's reformat code action**: When enabled, **Reformat Code** (`Cmd+Alt+L` on macOS / `Ctrl+Alt+L` on Windows/Linux, also on directories) formats whole files with a supported extension with Spotless instead of the standard IDE formatter. Formatting runs in the background with a progress indicator. Reformatting a selection, files with other extensions and automatic formatting (for example after refactorings) still use the IDE formatter. *Optimize Imports* is not affected.
- **Supported Extensions**: Comma-separated list of file extensions to format (e.g., `java,xml,kt`).
- **Show error notifications**: Balloon notifications for configuration problems and formatting errors (on by default). An identical problem is shown only once until a file was formatted successfully, the settings changed or 10 minutes passed, so a broken configuration does not produce a balloon on every save. The current status is always visible in the status bar widget.
- **Show a notification after each successful formatting**: Off by default, so saving does not produce a balloon every time.

### Commit Check
Enable **Check Spotless formatting** in the commit dialog (or under **Settings > Version Control > Commit**, *Commit Checks*). Before the commit, the configured formatter is run on every committed project file with a supported extension, and its output is compared with the file content. Files that would change are listed as a commit problem; **Format with Spotless** formats them, so you can review and commit again. The check never modifies files and shows no formatter notifications; files the formatter cannot process (for example syntax errors) are logged and do not block the commit.

### 2. Configuration Modes

#### Mode: Formatter
Select and configure a specific formatting engine:

- **Eclipse Formatter**:
  - **Formatter XML**: Path to your Eclipse code formatter XML export file.
  - **Formatter Profile**: Select a specific named profile defined inside the XML file.
  - **Import Order File**: Path to your Eclipse-compatible `.importorder` file.
- **Google Java Format**:
  - Uses the google-java-format version bundled with the plugin (shown in the settings). Applies to `.java` files.
  - **Remove unused imports and sort imports**: Enabled by default, matching the google-java-format CLI.
- **Palantir Java Format**:
  - Uses the palantir-java-format version bundled with the plugin (shown in the settings) with the Palantir style. Applies to `.java` files.
  - **Remove unused imports and sort imports**: Enabled by default (separate option from Google Java Format).

#### Mode: Generic Spotless Steps
Trims trailing whitespace and ensures a final newline for all supported files.
- **Import order file** *(optional)*: An Eclipse-style import order file (e.g. `java.importorder`) applied to Java files.
  - *Hierarchical Search*: A relative path is searched upwards from the folder of the formatted file, but never above the project root. If nothing is found there, the path is resolved against the project root.
  - Spotless build scripts such as `spotless.gradle` are **not** evaluated. If such a file is configured, only the whitespace steps are applied and a warning is shown.

#### License Header (all modes)
- **License header file** *(optional)*: Applied to Java files after the formatter, like `licenseHeaderFile` in a Spotless build configuration. Everything before the first `package`, `import`, `class`, `public` or `module` keyword is replaced by the content of the file.
  - `$YEAR` in the file is replaced by the current year when the header is added; years in an existing matching header are kept.
  - The path is resolved against the project root. If the file does not exist, Java files are not formatted and a configuration error is shown.

### 3. Configuration from the Build File
Enable **Use Spotless configuration from build file** to take the Java formatter settings from your build instead of the settings above. The settings dialog shows what was detected in the project root (or why nothing was detected).

For each formatted file, the nearest `pom.xml`, `build.gradle.kts` or `build.gradle` with a Spotless Java configuration is used, searching upwards from the file's folder up to the project root (so modules inherit the configuration of their parent). Relative paths are resolved against the directory of that build file.

**Maven** (`pom.xml`, parsed with DOCTYPEs and external entities disabled): the `<java>` configuration of `com.diffplug.spotless:spotless-maven-plugin` (also in `<pluginManagement>`):

```xml
<java>
  <eclipse><file>${project.basedir}/config/eclipse.xml</file></eclipse>   <!-- or <googleJavaFormat/>, <palantirJavaFormat/> -->
  <importOrder><file>config/java.importorder</file></importOrder>        <!-- or <order>java,javax,org,com</order> -->
  <removeUnusedImports/>
</java>
```

`${basedir}`, `${project.basedir}` and properties defined in the same POM are expanded.

**Gradle** (`build.gradle` / `build.gradle.kts`): the build script is **not** executed, it is scanned statically for a literal block like

```kotlin
spotless {
    java {
        eclipse().configFile("config/eclipse.xml")      // or googleJavaFormat(), palantirJavaFormat()
        importOrderFile("config/java.importorder")      // or importOrder("java", "javax", "org", "com")
        removeUnusedImports()
    }
}
```

Paths may be string literals, `file("...")`, `rootProject.file("...")` or use `$rootDir` / `$projectDir`; Groovy calls without parentheses are supported as well.

**Limitations**: Only simple, literal configurations are recognised. Variables, version catalogs, `apply from:` script plugins, convention plugins in `buildSrc`, `subprojects { }` paths that differ per module, styles other than the default (e.g. AOSP) and other formatters (e.g. `prettier`) are not understood. In these cases the formatter settings of the IDE are used and a warning is shown once. Some Java steps are detected but not applied by the plugin (e.g. `licenseHeader` - use the *License header file* setting instead -, `removeUnusedImports` together with Eclipse, `importOrder` together with Google or Palantir Java Format); they are listed in the settings dialog. With Google Java Format, `removeUnusedImports` enables the *Remove unused imports and sort imports* option; with Palantir Java Format this option is always enabled, as Spotless' `palantirJavaFormat()` always sorts imports and removes unused imports.

### 4. Migrating from IDE Settings to the Build (Export)
If your team formats with an Eclipse formatter XML (or Google Java Format) that is only configured in the IDE, nothing stops unformatted code from reaching the main branch. **Tools > Export Spotless Configuration to Build File…** (or the *Export to Build File…* button in the settings) moves the configuration into the build, so CI can enforce it:

1. **Configure the plugin** as usual (formatter, formatter XML and profile, import order file) and check that formatting in the IDE gives the expected result.
2. **Export**: choose the build tool (the `build.gradle.kts`, `build.gradle` or `pom.xml` of the project root is detected), check the preview and click *Export*. The generated configuration contains the formatter (`eclipse().configFile(...)` with the formatter XML, or `googleJavaFormat("<bundled version>")` with `removeUnusedImports()` / `reorderImports(true)` if *Remove unused imports and sort imports* is enabled, or `palantirJavaFormat("<bundled version>")`), the import order file, the license header file (`licenseHeaderFile`) and `trimTrailingWhitespace()` / `endWithNewline()`. Paths are written relative to the build file. With *Insert into the build file*, the plugin `com.diffplug.spotless` is added to the `plugins { }` block and a `spotless { java { ... } }` block is appended (Gradle), or the `spotless-maven-plugin` is added to `<build><plugins>` (Maven); the change can be undone with *Undo*. Build files that already reference Spotless are never modified; copy the configuration to the clipboard instead and merge it by hand.
3. **Ratchet** *(optional)*: enable *Ratchet: only check files changed since* `origin/main` to add `ratchetFrom`. Spotless then only checks (and `spotlessApply` only formats) files that changed since that Git reference, so an existing code base can adopt Spotless without one big reformatting commit. Alternatively, run `./gradlew spotlessApply` / `mvn spotless:apply` once and commit the result.
4. **Share one configuration**: enable *Use the configuration from the build file from now on* (sets *Use Spotless configuration from build file*), so the IDE reads the formatter settings from the build and both can no longer drift apart.
5. **Enforce it in CI**: run `./gradlew spotlessCheck` or `mvn spotless:check` in your pipeline. Note that the Gradle plugin adds `spotlessCheck` to `check` (and thus `build`) by default, so `./gradlew build` already fails for unformatted files.

**Eclipse formatter profiles**: Spotless only accepts formatter XML files with exactly one profile (it fails with *"Formatter configuration file contains multiple profiles"*). If the XML contains several profiles, the dialog shows a warning and offers to write a single-profile copy (`<name>-<profile>.xml`, next to the original) with the profile selected in the plugin, and references this copy instead.

**Not exported**: options of the IDE plugin that have no build equivalent (supported extensions, actions on save) and, for Gradle, multi-module setups: the block configures the root project only; use `allprojects { }` / a convention plugin for subprojects. In the *Generic Spotless steps* mode, only the whitespace steps and the import order are exported; the plugin cannot read such a configuration back, as it has no Java formatter. The exported Spotless plugin versions (Gradle plugin and Maven plugin) are the latest ones at the time of the plugin release and can be updated in the build file.

---

## 🛠️ Development

This project is built with **Kotlin** and **Gradle (Kotlin DSL)** using the [IntelliJ Platform Gradle Plugin (2.x)](https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin.html).

### Useful Gradle Tasks

```bash
# Launch a development instance of IntelliJ IDEA with the plugin loaded
./gradlew runIde

# Run all unit and integration tests
./gradlew test

# Check binary compatibility with the recommended IDE versions (IntelliJ Plugin Verifier)
./gradlew verifyPlugin

# Build the distributable plugin ZIP archive (outputs to build/distributions/)
./gradlew buildPlugin

# Publish the plugin to JetBrains Marketplace (requires JETBRAINS_TOKEN)
./gradlew publishPlugin
```

### Predefined Run Configurations

Pre-configured run targets located under `.run/`:
- **Run Plugin**: Launches the plugin in a sandbox IDE (`runIde`).
- **Run Tests**: Executes test suite (`test`).
- **Run Verifications**: Executes plugin verifications (`verifyPlugin`).

---

## 📁 Project Structure

```text
.
├── .run/                                # Predefined Run/Debug configurations
├── gradle/
│   ├── wrapper/                         # Gradle Wrapper files
│   └── libs.versions.toml               # Version catalog
├── src/
│   ├── main/
│   │   ├── kotlin/de/spotlessformatplugin/
│   │   │   ├── SpotlessBundle.kt        # Localized UI and notification texts
│   │   │   ├── actions/                 # Export to build file (action and dialog)
│   │   │   ├── actionsonsave/           # Actions on Save integration (SpotlessActionOnSave, info provider)
│   │   │   ├── formatting/              # Formatting service used by Reformat Code
│   │   │   ├── statusbar/               # "Spotless: OK / error" status bar widget
│   │   │   ├── services/                # Core formatting services & logic
│   │   │   │   ├── BuildConfigDetector.kt # Reads the Spotless configuration from pom.xml / build.gradle(.kts)
│   │   │   │   ├── BuildConfigService.kt  # Applies the detected build configuration to the settings
│   │   │   │   ├── BuildConfigExporter.kt # Generates/inserts the Spotless configuration for the build file
│   │   │   │   ├── formatters/          # Engine implementations:
│   │   │   │   │   ├── EclipseFormatter.kt
│   │   │   │   │   ├── GoogleJavaFormatFormatter.kt
│   │   │   │   │   ├── LicenseHeaderFormatter.kt
│   │   │   │   │   ├── PalantirJavaFormatFormatter.kt
│   │   │   │   │   └── SpotlessConfigFormatter.kt
│   │   │   │   ├── DocumentUpdater.kt   # Applies results as minimal line edits
│   │   │   │   ├── JdkCompilerAccess.kt # Grants google-/palantir-java-format access to jdk.compiler
│   │   │   │   ├── SpotlessConfigResolver.kt
│   │   │   │   ├── NotificationDeduplicator.kt # Shows an identical problem only once
│   │   │   │   ├── SpotlessNotifier.kt
│   │   │   │   ├── SpotlessPaths.kt     # Project-relative path resolution
│   │   │   │   ├── SpotlessRunner.kt    # Snapshot -> format in background -> apply if unchanged
│   │   │   │   ├── SpotlessStatus.kt    # Last problem and shown notifications per project
│   │   │   │   └── SpotlessSettingsValidator.kt
│   │   │   └── settings/                # Settings UI and Persistent State Component
│   │   │       ├── SpotlessFormatConfigurable.kt
│   │   │       └── SpotlessFormatSettings.kt
│   │   └── resources/
│   │       ├── messages/                # I18n resource bundles (SpotlessBundle.properties)
│   │       └── META-INF/                # plugin.xml & plugin icon
│   └── test/
│       └── kotlin/de/spotlessformatplugin/
│           ├── actionsonsave/           # Actions on save tests
│           ├── formatting/              # Formatting service tests
│           ├── services/                # Service & Formatter unit tests
│           └── settings/                # Settings tests
├── build.gradle.kts                     # Gradle build script
├── settings.gradle.kts                  # Gradle project settings
├── gradle.properties                    # Project properties & caching config
├── CHANGELOG.md                         # Release history & notes
├── LICENSE                              # Apache 2.0 License
└── README.md                            # Documentation
```

---

## 🧪 Testing

Tests are written using **JUnit 5** and **JUnit 4** (via the vintage engine) alongside the IntelliJ Platform test framework:

```bash
./gradlew test
```

---

## 📄 License

Distributed under the Apache 2.0 License. See [LICENSE](LICENSE) for details.
