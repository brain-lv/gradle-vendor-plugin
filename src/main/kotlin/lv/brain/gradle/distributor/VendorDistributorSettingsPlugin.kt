/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor


import lv.brain.gradle.core.CategoryRule
import lv.brain.gradle.core.CompilePackages
import lv.brain.gradle.core.DependencyExcludes
import lv.brain.gradle.core.DependencyOverrides
import lv.brain.gradle.core.DistributorVendorConfig
import lv.brain.gradle.core.GitExcludeSource
import lv.brain.gradle.core.GradleSupport
import lv.brain.gradle.core.GroupRule
import lv.brain.gradle.core.PathPatterns
import lv.brain.gradle.core.VendorHttpSettings
import lv.brain.gradle.core.VendorRepositoryLayout.addVendorIvyRepository
import lv.brain.gradle.patcher.VendorPatcherExtension
import lv.brain.gradle.patcher.VendorPatcherPlugin
import org.gradle.api.Action
import org.gradle.api.GradleException
import org.gradle.api.IsolatedAction
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.initialization.ProjectDescriptor
import org.gradle.api.initialization.Settings
import org.gradle.api.logging.Logging
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.TaskProvider
import java.io.File
import javax.inject.Inject

/**
 * Selects the jars of one category inside `vendorDistributor { category("<name>") { ... } }`.
 *
 * Each category becomes a bundle that consumers add with `vendor.bundle("<name>")`.
 *
 * @property name the category name; it is also the name of the published bundle.
 */
open class CategorySpec(val name: String) {
    internal val patterns = mutableListOf<String>()

    /**
     * Adds jars to this category by Ant-style patterns relative to the vendor directory.
     *
     * A pattern that names a directory (`client/lib` or `client/lib/`) selects every jar below it, and a leading
     * `<vendor dir name>/` is accepted. A jar belongs to the first category whose pattern matches it; only jars matched
     * by some category are packaged; `include("**")` makes a category that takes every jar the others leave.
     *
     * ```kotlin
     * category("client") { include("client/lib", "shared/client-api.jar") }
     * ```
     *
     * @param globs one or more Ant-style patterns (`*`, `**`, `?`).
     */
    fun include(vararg globs: String) {
        patterns.addAll(globs)
    }
}

/**
 * Selects the files of the vendor folder that go into a distribution ZIP, inside
 * `vendorDistributor { distributionZip { ... } }` or `slimDistributionZip { ... }`.
 *
 * The generated `ivy/` folder, the module graph and every jar of a category are always packaged.
 */
open class ZipContentSpec {
    internal val includes = mutableListOf<String>()
    internal val excludes = mutableListOf<String>()

    /**
     * Packages the files matching these Ant-style patterns, relative to the vendor directory. `*` alone means every file.
     *
     * @param patterns one or more patterns (`*`, `**`, `?`).
     */
    fun include(vararg patterns: String) {
        includes.addAll(patterns)
    }

    /**
     * Leaves out the files matching these Ant-style patterns, even when an include matches them.
     *
     * @param patterns one or more patterns (`*`, `**`, `?`).
     */
    fun exclude(vararg patterns: String) {
        excludes.addAll(patterns)
    }
}

/**
 * Fixes to the dependencies the plugin finds between the jars, inside `vendorDistributor { dependencies { ... } }`. The
 * same as `vendor.dependencies.ignore`, `vendor.dependencies.add` and `vendor.dependencies.remove`.
 */
open class DependencyFixesSpec {
    internal val ignores = mutableListOf<String>()
    internal val adds = mutableListOf<String>()
    internal val removes = mutableListOf<String>()

    /**
     * Classes, packages and jars the dependency check ignores: they create no dependency, and no dependency on the jar
     * that holds them. An entry with `/` or ending in `.jar` is a jar (a path prefix in the vendor directory, such as
     * `client/lib/legacy-`, or an Ant-style pattern); any other entry is a class or package (`com.vendor.shaded`,
     * `com.*.internal.**`).
     */
    fun ignore(vararg entries: String) {
        ignores.addAll(entries)
    }

    /** Dependencies added to the found ones, as `from->to` with the module names of `module-dependencies.json`. */
    fun add(vararg entries: String) {
        adds.addAll(entries)
    }

    /** Found dependencies that are dropped, as `from->to` with the module names of `module-dependencies.json`. */
    fun remove(vararg entries: String) {
        removes.addAll(entries)
    }
}

/**
 * The group rules of `vendorDistributor { rules { ... } }`: they give jars without Maven metadata their group, like
 * `vendor.rule.<n>` lines, and are tried in the order they are written, before the `vendor.rule.<n>` lines.
 *
 * ```kotlin
 * rules {
 *     file("""^(spring-[a-z-]+)-(\d.*)\.jar$""", "org.springframework", "open-source")
 *     packages(listOf("com.acme.engine", "com.acme.util"), "com.acme", "vendor-private")
 *     packages("org.example", "org.example")
 * }
 * ```
 *
 * The origin is optional: `open-source`, `vendor-public` or `vendor-private` (see `vendor.rule.<n>`).
 */
open class GroupRulesSpec {
    internal val rules = mutableListOf<GroupRule>()

    /**
     * A rule on the file name: group 1 of [regex] is the name, group 2 (optional) the version.
     *
     * @param regex matched against the whole file name, such as `^(spring-[a-z-]+)-(\d.*)\.jar$`.
     */
    @JvmOverloads
    fun file(regex: String, group: String, origin: String? = null) {
        rules += parse("file(\"$regex\", ...)", "$regex -> ${target(group, origin)}")
    }

    /**
     * A rule on the packages of the classes: it takes every jar with a class in one of [packages] or below them. The
     * name and version come from the file name.
     */
    @JvmOverloads
    fun packages(packages: List<String>, group: String, origin: String? = null) {
        rules += parse("packages(${packages.joinToString()}, ...)", "${GroupRule.PACKAGE_PREFIX}${packages.joinToString(",")} -> ${target(group, origin)}")
    }

    /** [packages] for one package. */
    @JvmOverloads
    fun packages(pkg: String, group: String, origin: String? = null) = packages(listOf(pkg), group, origin)

    /** A rule written as a `vendor.rule.<n>` value: `<regex> -> <group> [origin]` or `package:<packages> -> <group> [origin]`. */
    fun add(rule: String) {
        rules += parse("add(\"$rule\")", rule)
    }

    private fun target(group: String, origin: String?) = group.trim() + (origin?.let { " ${it.trim()}" } ?: "")

    private fun parse(where: String, raw: String): GroupRule =
        runCatching { GroupRule.parse("rules { $where }", raw) }.getOrElse { throw org.gradle.api.GradleException(it.message ?: "Invalid rule $where", it) }
}

/**
 * The `vendorDistributor { }` block in `settings.gradle(.kts)`, added by the `lv.brain.vendor-distributor` plugin.
 *
 * Every `vendor.*` key can be given here with [property]; the most used ones also have a typed property. A typed
 * property that is set wins over everything else; `property(...)` entries win over `vendor.local.properties` and
 * `vendor.properties`, but not over `-P`, `-D` or environment variables.
 *
 * ```kotlin
 * vendorDistributor {
 *     compilePackages.add("com.vendor")
 *     category("client") { include("client/lib") }
 *     category("server") { include("server/lib") }
 *     property("vendor.publish.url", "https://repo.acme.com/vendor")
 * }
 * ```
 */
open class VendorDistributorSettingsExtension @Inject constructor(objects: ObjectFactory) {
    /**
     * Whether smaller `-slim.jar` copies of the jars are generated for compilation.
     * The original jars are still used at runtime and in tests. Defaults to `vendor.slimJars`, otherwise `false`.
     */
    val slimJars: Property<Boolean> = objects.property(Boolean::class.java)
    /**
     * The directory that holds the vendor jars. Defaults to `vendor.dir`, otherwise `<root>/vendor`.
     * The generated Ivy repository is written to its `ivy/` subdirectory.
     */
    val vendorDir: Property<File> = objects.property(File::class.java)

    /**
     * Package prefixes (`com.vendor`) of the jars that consumers compile against.
     *
     * Every other jar is only on the runtime classpath, except jars that the public API of a compile jar needs.
     * When empty, every jar is a compile jar. Defaults to `vendor.compilePackages`.
     */
    val compilePackages: ListProperty<String> = objects.listProperty(String::class.java)

    /**
     * How hidden a member of a compile package class may be and still put the jars its signature uses on the compile
     * classpath: `public`, `protected`, `package` (package-private) or `private`. Defaults to `vendor.compileVisibility`,
     * otherwise `package` (public, protected and package-private members).
     */
    val compileVisibility: Property<String> = objects.property(String::class.java)

    /**
     * The Java version (`org.gradle.jvm.version`) a module declares when its classes need different ones, as a jar built
     * for Java 8 that carries a few classes for Java 22: `main` (the version most classes need), `lowest`, `highest`
     * (the newest class), `off` (none) or a version number. Defaults to `vendor.jvmVersion`, otherwise `main`.
     */
    val jvmVersion: Property<String> = objects.property(String::class.java)

    /**
     * The same choice as [jvmVersion] for single modules, by module name (`jvmVersions.put("jline", "8")`). Defaults to
     * the `vendor.jvmVersion.<module>` entries.
     */
    val jvmVersions: MapProperty<String, String> = objects.mapProperty(String::class.java, String::class.java)

    /**
     * Whether and where jars without Maven metadata are identified by their SHA-1, and then their file name: `off`,
     * `central` (Maven Central's search), `settings` (the first Artifactory repository of `settings.gradle(.kts)`) or
     * the URL of an Artifactory. Defaults to `vendor.identify`, otherwise `off`.
     */
    val identify: Property<String> = objects.property(String::class.java)

    /** When `true`, every check fails the build instead of warning. Defaults to `vendor.strict`, otherwise `false`. */
    val strict: Property<Boolean> = objects.property(Boolean::class.java)

    /**
     * The checks that do not run: `missingClasses`, `jpms`, `licenses`, `pom`, `maven`. Defaults to `vendor.checks.off`.
     */
    val checksOff: ListProperty<String> = objects.listProperty(String::class.java)

    /**
     * Folders and files of the vendor directory that are never scanned or packaged, as Ant-style patterns or folder
     * names (`tools`, `**` + `/test-data`). The generated `ivy/`, a top-level `build/` and hidden folders such as
     * `.gradle` are always left out. Defaults to `vendor.exclude`.
     */
    val exclude: ListProperty<String> = objects.listProperty(String::class.java)

    /**
     * Classes and packages (`com.vendor.jdk22`, `com.vendor.Old*`) that are not seen: they make no dependency and no
     * dependency on their jar, the missing class check skips them, and they do not count for the Java version of their
     * jar. They are still packaged. Defaults to `vendor.ignore`.
     */
    val ignore: ListProperty<String> = objects.listProperty(String::class.java)

    /**
     * Required: the group of the bundles consumers depend on (`<group>.bundle:<category>:<version>`) and of the
     * distribution. Defaults to `vendor.group`.
     */
    val group: Property<String> = objects.property(String::class.java)

    /**
     * Required: the base group of the jars whose group could not be recovered (no pom, rule, search hit or group in the
     * manifest); they become `<jarGroup>.<category>:<name>:<version>`. Defaults to `vendor.jarGroup`.
     */
    val jarGroup: Property<String> = objects.property(String::class.java)

    /**
     * Which distribution ZIPs are built: `full` (`vendor-sdk-<version>.zip`, the default), `slim`
     * (`vendor-sdk-<version>-slim.zip`, only the jars of a category, the generated `ivy/` folder and the files of
     * [slimDistributionZip]) or `both`. Defaults to `vendor.zip`.
     */
    val zip: Property<String> = objects.property(String::class.java)

    /**
     * Whether the code of jars that carry a `pom.xml` is compared with the `pom.xml`: `off`, `warn` (names each vendor
     * jar their code uses but their `pom.xml` does not list) or `add` (also adds those dependencies).
     * `true` and `false` mean `warn` and `off`. Defaults to `vendor.pomCheck`, otherwise `off`.
     */
    val pomCheck: Property<String> = objects.property(String::class.java)

    /**
     * When `true`, the `lv.brain.vendor-patcher` plugin is applied to the root project and the numbered patches of
     * [patchesDir] are applied to a copy of the vendor folder (`build/vendor-patched/<name>`) before anything is
     * scanned or packaged. Defaults to `vendor.patcher`, otherwise `false`.
     */
    val patcher: Property<Boolean> = objects.property(Boolean::class.java)

    /** The folder with the numbered patch files. Defaults to `vendor.patchesDir`, otherwise `<root>/internal-patches`. */
    val patchesDir: Property<File> = objects.property(File::class.java)

    internal val zipContent = ZipContentSpec()
    internal val slimZipContent = ZipContentSpec()
    internal val dependencyFixes = DependencyFixesSpec()
    internal val rules = mutableListOf<CategoryRule>()
    internal val groupRules = GroupRulesSpec()
    internal val properties = linkedMapOf<String, String>()
    internal var customClassifier: CategoryClassifier? = null

    /**
     * Sets any `vendor.*` key, as a line of `vendor.properties` would: `property("vendor.publish.url", "https://...")`.
     * The value wins over `vendor.local.properties` and `vendor.properties`; `-P`, `-D` and environment variables win
     * over it.
     *
     * @param key the key, `vendor.` included.
     * @param value the value as `vendor.properties` would write it; lists are comma separated.
     */
    fun property(key: String, value: Any) {
        require(key.startsWith("vendor.")) { "vendorDistributor.property('$key', ...): the key must start with 'vendor.'." }
        properties[key] = when (value) {
            is Iterable<*> -> value.joinToString(",")
            is File -> value.path
            else -> value.toString()
        }
    }

    /**
     * Declares a category and selects its jars.
     *
     * ```kotlin
     * category("client") { include("client/lib") }      // Kotlin DSL
     * category('client') { include 'client/lib' }        // Groovy DSL
     * ```
     *
     * Can be called several times; categories are matched in the order they are declared, and a catch-all category
     * (`include("**")`) only after all others.
     *
     * @param name the category name, used as the bundle name (`vendor.bundle("<name>")`).
     * @param configure selects the jars of the category, see [CategorySpec.include].
     */
    fun category(name: String, configure: Action<in CategorySpec>) {
        val spec = CategorySpec(name)
        configure.execute(spec)
        rules.add(CategoryRule(name, spec.patterns.toList()))
    }

    /**
     * Group rules for jars without Maven metadata, tried in the order written and before the `vendor.rule.<n>` lines:
     *
     * ```kotlin
     * rules {
     *     file("""^(spring-[a-z-]+)-(\d.*)\.jar$""", "org.springframework", "open-source")
     *     packages(listOf("com.acme.engine", "com.acme.util"), "com.acme", "vendor-private")
     * }
     * ```
     *
     * @param configure the rules, see [GroupRulesSpec].
     */
    fun rules(configure: Action<in GroupRulesSpec>) {
        configure.execute(groupRules)
    }

    /**
     * Fixes the dependencies the plugin finds: `dependencies { ignore("com.vendor.shaded"); add("app->extra") }`.
     *
     * @param configure the fixes, see [DependencyFixesSpec].
     */
    fun dependencies(configure: Action<in DependencyFixesSpec>) {
        configure.execute(dependencyFixes)
    }

    /**
     * Selects the files of the vendor folder packaged into `vendor-sdk-<version>.zip`. Without includes every file is
     * packaged; defaults to `vendor.zip.include`.
     *
     * ```kotlin
     * distributionZip { include("client", "server", "docs"); exclude("docs/internal") }
     * ```
     *
     * @param configure selects the files, see [ZipContentSpec].
     */
    fun distributionZip(configure: Action<in ZipContentSpec>) {
        configure.execute(zipContent)
    }

    /**
     * Selects further files packaged into `vendor-sdk-<version>-slim.zip` (see [zip]); without includes it holds no
     * other files. Defaults to `vendor.zip.slimInclude`.
     *
     * @param configure selects the files, see [ZipContentSpec].
     */
    fun slimDistributionZip(configure: Action<in ZipContentSpec>) {
        configure.execute(slimZipContent)
    }

    /**
     * Assigns categories by code instead of (or in addition to) [category] includes.
     *
     * The function gets the path of each jar relative to the vendor directory and the jar file, and returns the
     * category name, or `null` to leave the jar to the include patterns. A build that uses a classifier cannot be stored
     * in the configuration cache, and `resolveVendorModules` then always runs.
     *
     * @param fn the classifier, see [CategoryClassifier].
     */
    fun classifier(fn: CategoryClassifier) {
        customClassifier = fn
    }
}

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
            val loaded = DistributorVendorConfig.load(
                settings, dslExt.properties, typed.overrides(), lenient = initOnly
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

            settings.gradle.lifecycle.beforeProject(
                PrepareDistributorProject(effectiveConfig, dslExt.customClassifier, settingsRepository?.password)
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
    private val settingsPassword: String? = null
) : IsolatedAction<Project> {
    override fun execute(project: Project) {
        project.repositories.addVendorIvyRepository(DISTRIBUTOR_REPOSITORY_NAME, config.vendorDir)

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

/**
 * The `vendorDistributor` extension of each project in a distributor build, set up by the settings plugin.
 *
 * Gives build scripts read access to the effective configuration and the bundle coordinates.
 */
open class VendorDistributorProjectExtension {
    /** The effective configuration: `vendor.properties` merged with the `vendorDistributor { }` block. */
    lateinit var vendorConfig: DistributorVendorConfig
    /** The classifier set with [VendorDistributorSettingsExtension.classifier], or `null`. */
    var customClassifier: CategoryClassifier? = null

    /** The password of the Artifactory repository of `settings.gradle(.kts)` that `identifyVendorJars` searches, or `null`. */
    internal var identifyPassword: String? = null

    /**
     * The categories that limit which jars are read: all of them, as jars outside every category are left out, or none
     * (read every jar) with a custom classifier, since only it knows the category of a jar.
     */
    fun scannedCategories(): List<CategoryRule> =
        if (customClassifier == null) vendorConfig.categoryRules else emptyList()

    /** The categories known from the configuration alone, without reading any jar. */
    fun declaredCategories(): List<String> = vendorConfig.categoryRules.map { it.category }.distinct()

    /**
     * The dependency notation of a category bundle, `<group>.bundle:<category>:<version>`.
     *
     * @param category the category name.
     */
    fun bundle(category: String): String =
        "${vendorConfig.group}.bundle:$category:${vendorConfig.version}"
}

/**
 * Applied to every project of a distributor build by [VendorDistributorSettingsPlugin]; do not apply it yourself.
 *
 * Adds the [VendorDistributorProjectExtension], a `vendor<Category>` configuration per declared category, and, in the
 * root project, the `resolveVendorModules`, `generateVendorIvyRepo` and `packageVendorDistribution` tasks.
 */
class VendorDistributorProjectPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val ext = project.extensions.create("vendorDistributor", VendorDistributorProjectExtension::class.java)

        project.afterEvaluate {
            ext.declaredCategories().forEach { category ->
                val cfgName = "vendor" + category.split('-').joinToString("") { part ->
                    part.replaceFirstChar { it.uppercase() }
                }
                if (configurations.findByName(cfgName) == null) {
                    val cfg = configurations.create(cfgName)
                    dependencies.add(cfg.name, ext.bundle(category))
                }
            }
        }

        if (project.path == ":") registerTasks(project, ext)
    }

    private fun registerTasks(project: Project, ext: VendorDistributorProjectExtension) {
        val vendorDir = project.layout.dir(project.provider { ext.vendorConfig.vendorDir })
        val ivyDir = project.layout.dir(project.provider { File(ext.vendorConfig.vendorDir, VendorJarScanner.IVY_DIR_NAME) })
        val graphFile = project.layout.buildDirectory.file("vendor/module-dependencies.json")

        project.tasks.register(INIT_TASK, InitVendorDistributorTask::class.java) {
            group = "vendor"
            description = "Suggests a vendor.properties (categories, group rules, compile packages) for the jars of the vendor folder."
            this.vendorDir.set(vendorDir)
            scanExcludes.set(project.provider { ext.vendorConfig.scanExcludes })
            groupRules.set(project.provider { ext.vendorConfig.groupRules })
            defaultGroup.set(project.provider { ext.vendorConfig.jarGroup.ifBlank { InitVendorDistributorTask.PLACEHOLDER_GROUP } })
            bundleGroup.set(project.provider { ext.vendorConfig.group.ifBlank { InitVendorDistributorTask.PLACEHOLDER_GROUP } })
            versionString.set(project.provider { ext.vendorConfig.version })
            suggestionFile.set(project.layout.buildDirectory.file("vendor/vendor.properties.suggested"))
        }

        val identify = project.tasks.register("identifyVendorJars", IdentifyVendorJarsTask::class.java) {
            group = "vendor"
            description = "Looks up the vendor jars without Maven metadata by SHA-1 and file name in Artifactory or Maven Central."
            this.vendorDir.set(vendorDir)
            scanExcludes.set(project.provider { ext.vendorConfig.scanExcludes })
            scannedCategories.set(project.provider { ext.scannedCategories() })
            groupRules.set(project.provider { ext.vendorConfig.groupRules })
            repositoryUrl.set(project.provider { ext.vendorConfig.identifyUrl ?: IdentifyRepository.MAVEN_CENTRAL_SEARCH })
            username.set(project.provider { ext.vendorConfig.identifyUsername })
            password.set(
                project.providers.gradleProperty("vendor.identify.password")
                    .orElse(project.providers.environmentVariable("VENDOR_IDENTIFY_PASSWORD"))
                    .orElse(project.provider { ext.identifyPassword })
            )
            identitiesFile.set(project.layout.buildDirectory.file("vendor/jar-identities.properties"))
            logDir.set(project.layout.buildDirectory.dir("vendor/logs"))
            cacheDir.set(File(project.gradle.gradleUserHomeDir, "caches/vendor-identify"))
            configureHttp(http, project, ext)
        }

        val resolve = project.tasks.register("resolveVendorModules", ResolveModuleDependenciesTask::class.java) {
            group = "vendor"
            description = "Selects vendor JARs by the category includes and resolves the dependencies between them."
            this.vendorDir.set(vendorDir)
            defaultOrg.set(project.provider { ext.vendorConfig.jarGroup })
            defaultVersion.set(project.provider { ext.vendorConfig.version })
            categoryRules.set(project.provider { ext.vendorConfig.categoryRules })
            groupRules.set(project.provider { ext.vendorConfig.groupRules })
            compilePackages.set(project.provider { ext.vendorConfig.compilePackages })
            compileVisibility.set(project.provider { ext.vendorConfig.compileVisibility })
            jvmVersion.set(project.provider { ext.vendorConfig.jvmVersion })
            jvmVersionOverrides.set(project.provider { ext.vendorConfig.jvmVersions })
            if (ext.vendorConfig.identify) identitiesFile.set(identify.flatMap { it.identitiesFile })
            identifyRepository.set(project.provider {
                ext.vendorConfig.takeIf { it.identify }?.let { it.identifyUrl ?: "Maven Central" }
            })
            dependencyExcludeClasses.set(project.provider { ext.vendorConfig.dependencyExcludeClasses })
            ignoreClasses.set(project.provider { ext.vendorConfig.ignoreClasses })
            dependencyExcludeJars.set(project.provider { ext.vendorConfig.dependencyExcludeJars })
            scanExcludes.set(project.provider { ext.vendorConfig.scanExcludes })
            scannedCategories.set(project.provider { ext.scannedCategories() })
            dependencyAdd.set(project.provider { ext.vendorConfig.dependencyAdd })
            dependencyRemove.set(project.provider { ext.vendorConfig.dependencyRemove })
            pomCheck.set(project.provider { ext.vendorConfig.pomCheck })
            missingClasses.set(project.provider { ext.vendorConfig.missingClasses })
            missingClassesScope.set(project.provider { ext.vendorConfig.missingClassesScope })
            licenseAllow.set(project.provider { ext.vendorConfig.licensesAllow })
            licenseDeny.set(project.provider { ext.vendorConfig.licensesDeny })
            licenseUnknown.set(project.provider { ext.vendorConfig.licensesUnknown })
            jpmsCheck.set(project.provider { ext.vendorConfig.jpmsCheck })
            skipUnclassified.set(true)
            dependencyGraphFile.set(graphFile)
            logDir.set(project.layout.buildDirectory.dir("vendor/logs"))

            ext.customClassifier?.let { custom ->
                classifier = custom
                outputs.upToDateWhen { false }
                outputs.cacheIf { false }
                notCompatibleWithConfigurationCache("vendorDistributor { classifier { ... } } is a lambda")
            }
        }

        val generate = project.tasks.register("generateVendorIvyRepo", GenerateVendorIvyRepoTask::class.java) {
            group = "vendor"
            description = "Generates the virtual Ivy repository (module metadata, slim JARs, category bundles) in the vendor directory."
            this.vendorDir.set(vendorDir)
            dependencyGraphFile.set(resolve.flatMap { it.dependencyGraphFile })
            versionString.set(project.provider { ext.vendorConfig.version })
            bundleGroup.set(project.provider { "${ext.vendorConfig.group}.bundle" })
            slimJars.set(project.provider { ext.vendorConfig.slimJars })
            scanExcludes.set(project.provider { ext.vendorConfig.scanExcludes })
            scannedCategories.set(project.provider { ext.scannedCategories() })
            this.ivyDir.set(ivyDir)
        }

        project.tasks.register(SBOM_TASK, GenerateVendorSbomTask::class.java) {
            group = "vendor"
            description = "Writes a CycloneDX bill of materials of the vendor jars (build/vendor/vendor-sbom.cdx.json)."
            dependencyGraphFile.set(resolve.flatMap { it.dependencyGraphFile })
            versionString.set(project.provider { ext.vendorConfig.version })
            defaultGroup.set(project.provider { ext.vendorConfig.group })
            sbomFile.set(project.layout.buildDirectory.file("vendor/${VendorSbom.FILE_NAME}"))
        }

        project.tasks.register("vendorReport", GenerateVendorReportTask::class.java) {
            group = "vendor"
            description = "Writes an HTML page of the vendor module graph (build/reports/vendor/index.html)."
            dependencyGraphFile.set(resolve.flatMap { it.dependencyGraphFile })
            versionString.set(project.provider { ext.vendorConfig.version })
            defaultGroup.set(project.provider { ext.vendorConfig.jarGroup })
            reportFile.set(project.layout.buildDirectory.file("reports/vendor/index.html"))
        }

        project.tasks.register("packageVendorDistribution", PackageVendorZipTask::class.java) {
            group = "vendor"
            description = "Packages the vendor folder and the generated ivy/ metadata into a distribution ZIP."
            wireZip(this, project, ext, resolve, generate, slim = false)
        }

        val export = project.tasks.register("exportVendorMavenRepository", ExportVendorMavenRepositoryTask::class.java) {
            group = "vendor"
            description = "Writes every vendor module and bundle as a Maven repository (build/vendor-maven-repo)."
            this.vendorDir.set(vendorDir)
            scanExcludes.set(project.provider { ext.vendorConfig.scanExcludes })
            scannedCategories.set(project.provider { ext.scannedCategories() })
            this.ivyDir.set(generate.flatMap { it.ivyDir })
            dependencyGraphFile.set(resolve.flatMap { it.dependencyGraphFile })
            versionString.set(project.provider { ext.vendorConfig.version })
            bundleGroup.set(project.provider { "${ext.vendorConfig.group}.bundle" })
            outputDir.set(project.layout.buildDirectory.dir("vendor-maven-repo"))
        }

        project.tasks.register("publishVendorMavenRepository", PublishVendorMavenRepositoryTask::class.java) {
            group = "vendor"
            description = "Uploads the Maven repository of exportVendorMavenRepository to vendor.publish.url."
            repositoryDir.set(export.flatMap { it.outputDir })
            url.set(project.provider { ext.vendorConfig.publishUrl })
            username.set(project.provider { ext.vendorConfig.publishUsername })
            password.set(
                project.providers.gradleProperty("vendor.publish.password")
                    .orElse(project.providers.environmentVariable("VENDOR_PUBLISH_PASSWORD"))
            )
            configureHttp(http, project, ext)
        }

        project.tasks.register("verifyVendorAgainstMaven", VerifyVendorAgainstMavenTask::class.java) {
            group = "vendor"
            description = "Checks the vendor jars and their dependencies against a Maven repository (Maven Central by default)."
            dependencyGraphFile.set(resolve.flatMap { it.dependencyGraphFile })
            this.vendorDir.set(vendorDir)
            repositoryUrl.set(project.provider { ext.vendorConfig.mavenCheckUrl })
            defaultGroup.set(project.provider { ext.vendorConfig.group })
            jarGroup.set(project.provider { ext.vendorConfig.jarGroup })
            failOn.set(project.provider { ext.vendorConfig.mavenCheckFailOn })
            licenseAllow.set(project.provider { ext.vendorConfig.licensesAllow })
            licenseDeny.set(project.provider { ext.vendorConfig.licensesDeny })
            reportDir.set(project.layout.buildDirectory.dir("reports/vendor-maven-check"))
            cacheDir.set(File(project.gradle.gradleUserHomeDir, "caches/vendor-maven"))
            configureHttp(http, project, ext)
        }

        project.tasks.register("generateVendorSigningKey", GenerateVendorSigningKeyTask::class.java) {
            group = "vendor"
            description = "Creates an Ed25519 key pair for signing the distribution (build/vendor-signing)."
            outputDir.set(project.layout.buildDirectory.dir("vendor-signing"))
        }

        project.tasks.register("diffVendorDistribution", DiffVendorDistributionTask::class.java) {
            group = "vendor"
            description = "Compares the distribution with an earlier one (--baseline=<zip>); report in build/reports/vendor-diff."
            this.vendorDir.set(vendorDir)
            scanExcludes.set(project.provider { ext.vendorConfig.scanExcludes })
            scannedCategories.set(project.provider { ext.scannedCategories() })
            dependencyGraphFile.set(resolve.flatMap { it.dependencyGraphFile })
            baseline.convention(project.layout.file(project.provider { ext.vendorConfig.diffBaseline }))
            reportDir.set(project.layout.buildDirectory.dir("reports/vendor-diff"))
        }
    }

    internal companion object {
        fun configureHttp(http: VendorHttpSettings, project: Project, ext: VendorDistributorProjectExtension) {
            http.trustCertificates.from(project.provider { ext.vendorConfig.httpTrustCerts })
            http.trustStorePassword.set(
                project.providers.gradleProperty("vendor.http.trustStorePassword")
                    .orElse(project.providers.environmentVariable("VENDOR_HTTP_TRUST_STORE_PASSWORD"))
            )
        }

        /** Registers the slim ZIP task; with [onlySlim] (`vendor.zip=slim`) `packageVendorDistribution` builds only that one. */
        fun registerSlimZip(project: Project, onlySlim: Boolean = false) {
            val ext = project.extensions.getByType(VendorDistributorProjectExtension::class.java)
            val resolve = project.tasks.named("resolveVendorModules", ResolveModuleDependenciesTask::class.java)
            val generate = project.tasks.named("generateVendorIvyRepo", GenerateVendorIvyRepoTask::class.java)
            val slim = project.tasks.register(SLIM_ZIP_TASK, PackageVendorZipTask::class.java) {
                group = "vendor"
                description = "Packages only the vendor JARs of the categories and the generated ivy/ metadata into a slim distribution ZIP."
                wireZip(this, project, ext, resolve, generate, slim = true)
            }
            project.tasks.named("packageVendorDistribution") {
                dependsOn(slim)
                if (onlySlim) enabled = false
            }
        }

        private fun wireZip(
            task: PackageVendorZipTask,
            project: Project,
            ext: VendorDistributorProjectExtension,
            resolve: TaskProvider<ResolveModuleDependenciesTask>,
            generate: TaskProvider<GenerateVendorIvyRepoTask>,
            slim: Boolean
        ) {
            task.vendorDir.set(project.layout.dir(project.provider { ext.vendorConfig.vendorDir }))
            task.scanExcludes.set(project.provider { ext.vendorConfig.scanExcludes })
            task.scannedCategories.set(project.provider { ext.scannedCategories() })
            task.includes.set(project.provider { if (slim) ext.vendorConfig.slimZipInclude else ext.vendorConfig.zipInclude })
            task.excludes.set(project.provider { if (slim) ext.vendorConfig.slimZipExclude else ext.vendorConfig.zipExclude })
            task.ivyDir.set(generate.flatMap { it.ivyDir })
            task.dependencyGraphFile.set(resolve.flatMap { it.dependencyGraphFile })
            task.versionString.set(project.provider { ext.vendorConfig.version })
            task.sbomFile.set(project.tasks.named(SBOM_TASK, GenerateVendorSbomTask::class.java).flatMap { it.sbomFile })
            task.signingKey.set(
                project.providers.environmentVariable("VENDOR_SIGNING_KEY").orElse(
                    project.providers.fileContents(project.layout.file(project.provider { ext.vendorConfig.signingKeyFile })).asText
                )
            )
            val suffix = if (slim) "-slim" else ""
            task.outputZip.set(
                project.layout.buildDirectory.file(project.provider { "distributions/vendor-sdk-${ext.vendorConfig.version}$suffix.zip" })
            )
        }
    }
}

internal const val SLIM_ZIP_TASK = "packageVendorSlimDistribution"

internal const val INIT_TASK = "initVendorDistributor"

internal const val SBOM_TASK = "generateVendorSbom"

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
