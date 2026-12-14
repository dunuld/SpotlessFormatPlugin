<!-- Keep a Changelog guide -> https://keepachangelog.com -->

# SpotlessFormatPlugin Changelog

## [Unreleased]

### Added

- Commit check *Check Spotless formatting* (like `spotlessCheck`): reports committed files that are not formatted according to the Spotless settings, without modifying them, and offers to format them.
- Palantir Java Format as a third formatter type, using the bundled palantir-java-format (Palantir style, 120 columns, version shown in the settings). Like Google Java Format, it can remove unused imports and sort imports (own option, enabled by default).
- Optional license header file, applied to Java files in every mode with Spotless' license header step (like `licenseHeaderFile` in Spotless). `$YEAR` is replaced by the current year, years in an existing header are kept. A missing header file is reported as a configuration error.
- Status bar widget showing `Spotless: OK / warning / error` with the last problem as tooltip while Spotless is used (on save or for Reformat Code). A click opens the plugin settings.
- New option *Use Spotless configuration from build file* (off by default): the Java formatter (`eclipse` with its configuration file, `googleJavaFormat` or `palantirJavaFormat`), the import order and `removeUnusedImports` are read from the `spotless-maven-plugin` in `pom.xml` or from a literal `spotless { java { ... } }` block in `build.gradle(.kts)`. Only simple, literal Gradle configurations are recognised; otherwise the IDE settings are used and a warning is shown once. The settings dialog shows the detected configuration.
- New action *Tools > Export Spotless Configuration to Build File…* (also a button in the settings) for migrating from an IDE-only formatter setup to Spotless in the build: generates the Spotless Java configuration equivalent to the plugin settings (Eclipse formatter XML, Google Java Format or Palantir Java Format, import order file, license header file, trailing whitespace and final newline) for `build.gradle.kts`, `build.gradle` or `pom.xml`, with paths relative to the build file and an optional `ratchetFrom`. The configuration can be inserted into the build file of the project root (undoable; the Spotless Gradle plugin 8.12.0 or the spotless-maven-plugin 3.12.0 is added, existing Spotless configurations are never modified) or copied to the clipboard, and the plugin can switch to reading the configuration from the build file. Formatter XML files with several profiles, which Spotless rejects, can be exported as a single-profile copy.
- New option "Only format lines changed in VCS" (off by default) for *Actions on Save*: only the lines changed compared to the VCS base revision are formatted (Eclipse JDT regions, google-java-format and palantir-java-format character ranges, trailing whitespace on changed lines). Import ordering stays whole-file. Files that are not under VCS are formatted completely, unchanged files are skipped.

### Changed

- Less noisy notifications: an identical error or warning is shown only once until a file was formatted successfully, the settings changed or 10 minutes passed, instead of a balloon on every save.

- Requires IntelliJ IDEA 2026.1 (build 261) or newer, the first version that runs on Java 25. This is needed for Eclipse JDT Core 3.48, which requires Java 25. The project now builds with a Java 25 toolchain.
- Updated Eclipse JDT Core to 3.48.0 and Kotlin to 2.5.0.
- Parsed formatter configurations, import order steps and formatter instances are cached and reused instead of being rebuilt for every formatted file. The cache is invalidated automatically when a configuration file (path, modification time or size) or a relevant setting changes.
- The *Reformat Code* option now uses IntelliJ's formatting service API instead of replacing the Reformat Code action. Spotless formats whole files with a supported extension in the background, including when reformatting directories; selections and automatic formatting (e.g. after refactorings) keep using the IDE formatter.

## [0.3.0] - 2026-11-09

### Fixed

- Format on save now runs as an IntelliJ *Action on Save*: the formatted content is what gets saved, the file is no longer left modified, and only files of the current project are formatted (previously every open project formatted every saved file with its own settings).
- Formatting results are discarded if the document changed while a formatter was running, so nothing typed in the meantime is lost.
- Results are applied as minimal line edits instead of replacing the whole document, which preserves the caret, folding and undo history.
- Google Java Format works in the IDE: the required `jdk.compiler` packages are opened at runtime (previously it failed with an `IllegalAccessError`).
- Relative paths and `$PROJECT_DIR$` in the settings are resolved against the project root instead of the IDE's working directory.
- The Eclipse formatter uses the Java language level of the file's module instead of a fixed Java 17 level, and always emits `\n` line separators.
- The Reformat Code action formats all selected files and restores the original action when the plugin is unloaded.
- The formatter settings can be edited when only the Reformat Code override is enabled.
- Relative import order paths are no longer searched above the project root.

### Changed

- Google Java Format always uses the bundled version (shown in the settings). The ineffective version field has been removed. A new option removes unused imports and sorts imports (enabled by default).
- The "Spotless" mode has been renamed to "Generic Spotless steps" and documented accurately: it trims trailing whitespace, ensures a final newline and applies an optional import order file. Spotless build scripts are not evaluated, and a warning is shown if one is configured.
- Success notifications are off by default (new option). Error notifications have specific titles.
- UI and notification texts have been moved to the resource bundle.
- Requires IntelliJ IDEA 2025.3 (build 253) or newer. The project now builds with a Java 21 toolchain.

### Removed

- Prettier support. Projects that had Prettier selected fall back to the Eclipse formatter. The default supported extensions are now `java,xml`.

### Build

- Fixed the release asset upload (wrong file name pattern). The release workflow fails if the tag does not match the project version.
- CI uses JDK 21 and runs the IntelliJ Plugin Verifier. GitHub Actions are pinned to commit SHAs and updated by Dependabot.
- Change notes on JetBrains Marketplace are generated from this changelog.
- Removed banner images from the plugin JAR and dropped the stale `.iml` file.
