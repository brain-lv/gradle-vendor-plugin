/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.core.VendorConfigReport
import lv.brain.gradle.core.VendorConfigTask
import lv.brain.gradle.core.VendorPropertySource
import lv.brain.gradle.core.DistributorVendorConfig
import lv.brain.gradle.core.GitExcludeSource
import lv.brain.gradle.core.GradleSupport
import lv.brain.gradle.core.VendorRepositoryLayout.addVendorIvyRepository
import lv.brain.gradle.patcher.VendorPatcherExtension
import lv.brain.gradle.patcher.VendorPatcherPlugin
import org.gradle.api.GradleException
import org.gradle.api.IsolatedAction
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.initialization.ProjectDescriptor
import org.gradle.api.initialization.Settings
import org.gradle.api.logging.Logging
import java.io.File
/**
 * The `lv.brain.vendor-distributor` settings plugin: packages a folder of vendor jars as a versioned distribution.
 *
 * Apply it in `settings.gradle(.kts)` and configure it with `vendor.properties` and the `vendorDistributor { }` block
 * ([VendorDistributorSettingsExtension]). It adds these tasks to the root project:
 *
 * - `resolveVendorModules` selects jars by the category includes and resolves the dependencies between them
 * - `generateVendorIvyRepo` writes the Ivy repository (module metadata, slim jars, bundles) to `<vendorDir>/ivy`
 * - `packageVendorDistribution` runs both and zips the result to `build/distributions/vendor-sdk-<version>.zip`
 * - `initVendorDistributor` suggests a `vendor.properties` for the jars of the vendor folder
 *
 * Nothing is scanned or generated during configuration or IDE sync; all work happens when a task runs.
 */
class VendorDistributorSettingsPlugin : Plugin<Settings> {
    /** Stops the build with an example of both ways to write them when the group, jar group or every category is missing. */
    private fun requireSettings(config: DistributorVendorConfig, classifier: Boolean) {
        val missing = listOfNotNull(
            "vendor.group".takeIf { config.group.isBlank() },
            "vendor.jarGroup".takeIf { config.jarGroup.isBlank() },
            "a category (vendor.category.<name>)".takeIf { config.categoryRules.isEmpty() && !classifier }
        )
        if (missing.isEmpty()) return
        throw GradleException(
            """
            |Vendor distributor: ${missing.joinToString(", ")} must be set. In vendor.properties:
            |  vendor.group=com.acme.sdk            # the bundles consumers use: com.acme.sdk.bundle:<category>
            |  vendor.jarGroup=com.acme.unknown     # jars whose group cannot be found: com.acme.unknown.<category>:<name>
            |  vendor.category.core=**              # at least one category; ** takes every jar
            |or in settings.gradle(.kts):
            |  vendorDistributor {
            |      group.set("com.acme.sdk")
            |      jarGroup.set("com.acme.unknown")
            |      category("core") { include("**") }
            |  }
            |./gradlew initVendorDistributor suggests them for your vendor folder (build/vendor/vendor.properties.suggested).
            """.trimMargin()
        )
    }

    override fun apply(settings: Settings) {
        GradleSupport.requireSupported("lv.brain.vendor-distributor")
        val baseConfig = DistributorVendorConfig.loadFiles(settings)
        if (baseConfig.gitExclude) GitExcludeSource.ensure(settings)

        val dslExt = settings.extensions.create(
            "vendorDistributor",
            VendorDistributorSettingsExtension::class.java
        )
        val typed = TypedProperties(dslExt, baseConfig)
        typed.conventions()

        settings.gradle.settingsEvaluated {
            rejectPatternProjects(settings)

            val logger = Logging.getLogger(VendorDistributorSettingsPlugin::class.java)
            // initVendorDistributor helps write vendor.properties, so it runs while that is still the sample or incomplete.
            val initOnly = settings.gradle.startParameter.taskNames.let { names ->
                names.isNotEmpty() && names.all { it.substringAfterLast(':') == INIT_TASK }
            }
            var source: VendorPropertySource? = null
            val loaded = DistributorVendorConfig.load(
                settings, dslExt.properties, typed.overrides(), lenient = initOnly, source = { source = it }
            ) { logger.warn("Vendor: $it") }

            val sourceVendorDir = loaded.vendorDir
            val patcher = loaded.patcher
            val resolvedVendorDir = if (patcher) {
                File(settings.rootDir, "build/vendor-patched/${sourceVendorDir.name}")
            } else {
                sourceVendorDir
            }
            val fromSettings = loaded.identify && loaded.identifyUrl == DistributorVendorConfig.IDENTIFY_SETTINGS
            val settingsRepository = if (fromSettings) {
                IdentifyRepository.fromSettings(settings) ?: throw GradleException(
                    "vendor.identify=settings, but settings.gradle(.kts) declares no Artifactory repository (a Maven " +
                        "repository whose URL has /artifactory/ or a jfrog.io host). Give its URL to vendor.identify instead."
                )
            } else null

            val withRules = loaded.copy(
                categoryRules = dslExt.rules + loaded.categoryRules,
                groupRules = dslExt.groupRules.rules + loaded.groupRules
            )
            if (!initOnly) requireSettings(withRules, dslExt.customClassifier != null)
            val effectiveConfig = withRules.copy(
                identifyUrl = if (fromSettings) settingsRepository?.url else loaded.identifyUrl,
                identifyUsername = loaded.identifyUsername ?: settingsRepository?.username,
                vendorDir = resolvedVendorDir,
                patchSourceDir = if (patcher) sourceVendorDir else null,
                zipInclude = dslExt.zipContent.includes.toList().ifEmpty { loaded.zipInclude },
                zipExclude = dslExt.zipContent.excludes.toList().ifEmpty { loaded.zipExclude },
                slimZipInclude = dslExt.slimZipContent.includes.toList().ifEmpty { loaded.slimZipInclude },
                slimZipExclude = dslExt.slimZipContent.excludes.toList().ifEmpty { loaded.slimZipExclude }
            )

            settings.dependencyResolutionManagement {
                repositories {
                    addVendorIvyRepository(DISTRIBUTOR_REPOSITORY_NAME, resolvedVendorDir)
                }
            }

            val report = VendorConfigReport.lines(
                "lv.brain.vendor-distributor", checkNotNull(source),
                listOfNotNull(
                    "${dslExt.rules.size} category rule(s) in the settings block (they come before vendor.category.<name>)"
                        .takeIf { dslExt.rules.isNotEmpty() },
                    "${dslExt.groupRules.rules.size} group rule(s) in the settings block (they come before vendor.rule.<n>)"
                        .takeIf { dslExt.groupRules.rules.isNotEmpty() },
                    "A custom classifier of the settings block decides the categories".takeIf { dslExt.customClassifier != null }
                )
            )
            settings.gradle.lifecycle.beforeProject(
                PrepareDistributorProject(effectiveConfig, dslExt.customClassifier, settingsRepository?.password, report, VendorConfigReport.explanations(checkNotNull(source)))
            )
        }
    }
}

/**
 * The typed properties of [VendorDistributorSettingsExtension] and the keys they stand for. Their conventions come from
 * the files; a value that differs from its convention was set in the settings block and wins over every other source.
 */
private class TypedProperties(private val ext: VendorDistributorSettingsExtension, private val base: DistributorVendorConfig) {
    private class Entry(val key: String, val current: () -> Any?, val convention: Any?, val asValue: (Any?) -> String)

    private val list: (Any?) -> String = { (it as List<*>).joinToString(",") }
    private val text: (Any?) -> String = { it?.toString().orEmpty() }
    private val file: (Any?) -> String = { (it as File).path }

    private val entries = listOf(
        Entry("vendor.slimJars", { ext.slimJars.orNull }, base.slimJars, text),
        Entry("vendor.dir", { ext.vendorDir.orNull }, base.vendorDir, file),
        Entry("vendor.compilePackages", { ext.compilePackages.orNull }, base.compilePackages, list),
        Entry("vendor.compileVisibility", { ext.compileVisibility.orNull }, base.compileVisibility, text),
        Entry("vendor.jvmVersion", { ext.jvmVersion.orNull }, base.jvmVersion, text),
        Entry("vendor.identify", { ext.identify.orNull }, DistributorVendorConfig.identifyValue(base), text),
        Entry("vendor.strict", { ext.strict.orNull }, base.strict, text),
        Entry("vendor.checks.off", { ext.checksOff.orNull }, base.checksOff, list),
        Entry("vendor.exclude", { ext.exclude.orNull }, base.scanExcludes, list),
        Entry("vendor.ignore", { ext.ignore.orNull }, base.ignoreClasses, list),
        Entry("vendor.group", { ext.group.orNull }, base.group.ifEmpty { null }, text),
        Entry("vendor.jarGroup", { ext.jarGroup.orNull }, base.jarGroup.ifEmpty { null }, text),
        Entry("vendor.zip", { ext.zip.orNull }, base.zipMode, text),
        Entry("vendor.pomCheck", { ext.pomCheck.orNull }, base.pomCheck, text),
        Entry("vendor.patcher", { ext.patcher.orNull }, base.patcher, text),
        Entry("vendor.patchesDir", { ext.patchesDir.orNull }, base.patchesDir, file)
    )

    @Suppress("UNCHECKED_CAST")
    fun conventions() {
        ext.slimJars.convention(base.slimJars)
        ext.vendorDir.convention(base.vendorDir)
        ext.compilePackages.convention(base.compilePackages)
        ext.compileVisibility.convention(base.compileVisibility)
        ext.jvmVersion.convention(base.jvmVersion)
        ext.jvmVersions.convention(base.jvmVersions)
        ext.identify.convention(DistributorVendorConfig.identifyValue(base))
        ext.strict.convention(base.strict)
        ext.checksOff.convention(base.checksOff)
        ext.exclude.convention(base.scanExcludes)
        ext.ignore.convention(base.ignoreClasses)
        ext.group.convention(base.group.ifEmpty { null })
        ext.jarGroup.convention(base.jarGroup.ifEmpty { null })
        ext.zip.convention(base.zipMode)
        ext.pomCheck.convention(base.pomCheck)
        ext.patcher.convention(base.patcher)
        ext.patchesDir.convention(base.patchesDir)
    }

    /** The keys of the typed properties set in the settings block, with their values as `vendor.properties` writes them. */
    fun overrides(): Map<String, String> {
        val result = linkedMapOf<String, String>()
        entries.forEach { entry ->
            val value = entry.current()
            if (value != null && value != entry.convention) result[entry.key] = entry.asValue(value)
        }
        val jvmVersions = ext.jvmVersions.orNull.orEmpty()
        if (jvmVersions != base.jvmVersions) {
            jvmVersions.forEach { (module, value) -> result["vendor.jvmVersion.$module"] = value }
        }
        ext.version.orNull?.let { result["vendor.version"] = it }
        if (ext.denied.isNotEmpty()) result["vendor.licenses.deny"] = (base.licensesDeny + ext.denied).distinct().joinToString(",")
        val fixes = ext.dependencyFixes
        if (fixes.ignores.isNotEmpty()) result["vendor.dependencies.ignore"] = fixes.ignores.joinToString(",")
        if (fixes.adds.isNotEmpty()) result["vendor.dependencies.add"] = fixes.adds.joinToString(",")
        if (fixes.removes.isNotEmpty()) result["vendor.dependencies.remove"] = fixes.removes.joinToString(",")
        return result
    }
}

private const val DISTRIBUTOR_REPOSITORY_NAME = "VendorDistributorLocalIvy"

internal class PrepareDistributorProject(
    private val config: DistributorVendorConfig,
    private val classifier: CategoryClassifier?,
    private val settingsPassword: String? = null,
    private val configReport: List<String> = emptyList(),
    private val configHints: Map<String, String> = emptyMap()
) : IsolatedAction<Project> {
    override fun execute(project: Project) {
        project.repositories.addVendorIvyRepository(DISTRIBUTOR_REPOSITORY_NAME, config.vendorDir)
        if (project.path == ":") {
            project.tasks.register(VendorConfigReport.TASK_NAME, VendorConfigTask::class.java) {
                report.set(configReport)
                explanations.set(configHints)
            }
        }

        project.plugins.apply(VendorDistributorProjectPlugin::class.java)
        project.extensions.configure(VendorDistributorProjectExtension::class.java) {
            this.vendorConfig = config
            this.customClassifier = classifier
            this.identifyPassword = settingsPassword
        }

        if (project.path == ":" && config.slimZip) VendorDistributorProjectPlugin.registerSlimZip(project, onlySlim = !config.fullZip)

        val patchSource = config.patchSourceDir
        if (project.path == ":" && config.patcher && patchSource != null) {
            project.plugins.apply(VendorPatcherPlugin::class.java)
            project.extensions.configure(VendorPatcherExtension::class.java) {
                sourceDir.set(patchSource)
                config.patchesDir?.let { patchesDir.set(it) }
                outputDir.set(config.vendorDir)
            }
            listOfNotNull(
                "identifyVendorJars", "resolveVendorModules", "generateVendorIvyRepo", "packageVendorDistribution",
                SLIM_ZIP_TASK.takeIf { config.slimZip }
            ).forEach { name ->
                project.tasks.named(name) { dependsOn("applyVendorPatches") }
            }
        }
    }
}

private const val PATTERN_CHARS = "*?[]{}"

private fun ProjectDescriptor.descendants(): Sequence<ProjectDescriptor> =
    children.asSequence().flatMap { sequenceOf(it) + it.descendants() }

private fun rejectPatternProjects(settings: Settings) {
    val offenders = settings.rootProject.descendants()
        .filter { project -> project.name.any { it in PATTERN_CHARS } }
        .map { it.name }
        .toList()
    if (offenders.isEmpty()) return

    val example = offenders.first()
    throw GradleException(
        "The settings script calls include(...) with vendor file pattern(s) outside a category, which makes Gradle " +
            "create project(s) ${offenders.joinToString { "':$it'" }} instead of selecting jars.\n\n" +
            "Vendor patterns belong inside a category.\n" +
            "  Kotlin DSL (settings.gradle.kts):\n" +
            "    vendorDistributor {\n" +
            "        category(\"<name>\") { include(\"$example\") }\n" +
            "    }\n" +
            "  Groovy DSL (settings.gradle):\n" +
            "    vendorDistributor {\n" +
            "        category('<name>') { include '$example' }\n" +
            "    }\n" +
            "  or in vendor.properties:  vendor.category.<name>=$example\n\n" +
            "Move the include(...) call into a category block, or remove it."
    )
}
