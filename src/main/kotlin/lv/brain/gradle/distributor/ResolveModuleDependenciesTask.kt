/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.core.VendorProblems
import org.gradle.api.problems.Problems
import javax.inject.Inject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import lv.brain.gradle.core.CategoryRule
import lv.brain.gradle.core.ClassExcludes
import lv.brain.gradle.core.GroupRule
import lv.brain.gradle.core.JarExcludes
import lv.brain.gradle.core.LicensePolicy
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.LocalState
import org.gradle.api.logging.Logger
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * The `resolveVendorModules` task: selects the vendor jars and resolves the dependencies between them.
 *
 * Each jar below [vendorDir] is assigned to the first category whose include pattern matches it. The result, which
 * jars belong to the distribution and which of them each one needs, is written to [dependencyGraphFile].
 */
@CacheableTask
abstract class ResolveModuleDependenciesTask : DefaultTask() {
    /** Gradle's Problems API; the checks report their findings there as well. */
    @get:Inject
    protected abstract val problemsApi: Problems

    /** The directory that holds the vendor jars. */
    @get:Internal
    abstract val vendorDir: DirectoryProperty

    /** Folders and files below [vendorDir] that are never scanned, see [VendorDistributorSettingsExtension.exclude]. */
    @get:Input
    abstract val scanExcludes: ListProperty<String>

    /**
     * When not empty, only the jars one of these categories takes are read and fingerprinted; jars outside every
     * category are ignored. Empty: every jar (a default category, or a custom classifier).
     */
    @get:Input
    abstract val scannedCategories: ListProperty<CategoryRule>

    /** The jars below [vendorDir] that are scanned; `ivy/`, `build/`, hidden folders and [scanExcludes] are left out. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val vendorJars: FileTree
        get() = VendorJarScanner.jarTree(vendorDir, scanExcludes, scannedCategories)

    /** The name of [vendorDir]; include patterns may start with it. */
    @get:Input
    val vendorDirName: String
        get() = vendorDir.get().asFile.name

    /** Base group for jars without embedded coordinates. */
    @get:Input
    @get:Optional
    abstract val defaultOrg: Property<String>

    /** Version for jars whose file name carries none. */
    @get:Input
    @get:Optional
    abstract val defaultVersion: Property<String>

    /** The category include patterns, in declaration order. */
    @get:Input
    abstract val categoryRules: ListProperty<CategoryRule>

    /** Regex rules (`vendor.rule.<n>`) that give a group to jars without embedded coordinates. */
    @get:Input
    abstract val groupRules: ListProperty<GroupRule>

    @get:Input
    abstract val mavenExclude: Property<String>

    @get:Input
    abstract val mavenExcludeLicenses: Property<String>

    /** Package prefixes (`com.vendor`) of the jars that are compiled against; empty means all jars are. */
    @get:Input
    abstract val compilePackages: ListProperty<String>

    /**
     * `public`, `protected`, `package` or `private`: the most hidden members of the compile package classes (and of the
     * classes their signatures reach) whose signatures put further jars on the compile classpath.
     */
    @get:Input
    abstract val compileVisibility: Property<String>

    /**
     * Coordinates found for jars by `identifyVendorJars` (by SHA-1 or file name in a repository), or not set.
     */
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val identitiesFile: RegularFileProperty

    /** The repository `vendor.identify` searches, for the messages (`Maven Central` or its URL); not set when it is off. */
    @get:Input
    @get:Optional
    abstract val identifyRepository: Property<String>

    /**
     * The Java version a module declares when its classes need different ones: `main` (the version most classes need,
     * default), `lowest`, `highest`, `off` or a number. See [JvmVersionPolicy].
     */
    @get:Input
    abstract val jvmVersion: Property<String>

    /** Per module name, the same choice as [jvmVersion] (`vendor.jvmVersion.<module>`). */
    @get:Input
    abstract val jvmVersionOverrides: MapProperty<String, String>

    /** Classes and packages that the dependency check ignores. */
    @get:Input
    abstract val dependencyExcludeClasses: ListProperty<String>

    /** Classes and packages of `vendor.ignore`: ignored like [dependencyExcludeClasses], and for the Java version too. */
    @get:Input
    abstract val ignoreClasses: ListProperty<String>

    /** Jars (path prefix or Ant-style pattern) that the dependency check ignores. */
    @get:Input
    abstract val dependencyExcludeJars: ListProperty<String>

    /** Dependencies (`from->to` module names) added to the found ones. */
    @get:Input
    abstract val dependencyAdd: ListProperty<String>

    /** Found dependencies (`from->to` module names) that are dropped. */
    @get:Input
    abstract val dependencyRemove: ListProperty<String>

    /**
     * `off`, `warn` or `add`: whether the code of jars with a `pom.xml` is compared with the `pom.xml`, and whether the
     * vendor jars it uses but the `pom.xml` does not list are only reported or also added.
     */
    @get:Input
    abstract val pomCheck: Property<String>

    /**
     * `warn`, `fail` or `off`: what happens when vendor jars would break on the Java module path (one module name used
     * by several jars, or a package split between named modules).
     */
    @get:Input
    abstract val jpmsCheck: Property<String>

    /** `warn`, `fail` or `off`: what happens when vendor code uses classes that are in no vendor jar and not in the JDK. */
    @get:Input
    abstract val missingClasses: Property<String>

    /** Licence patterns a jar may have; empty means any licence that [licenseDeny] does not name. */
    @get:Input
    abstract val licenseAllow: ListProperty<String>

    /** Licence patterns no jar may have. */
    @get:Input
    abstract val licenseDeny: ListProperty<String>

    /** `warn`, `fail` or `off`: what happens to a jar without a known licence while a licence policy is set. */
    @get:Input
    abstract val licenseUnknown: Property<String>

    /**
     * `vendor` (default): only classes used by jars that are not known to be open source are reported as missing; those
     * only open-source jars use are usually their optional dependencies and are only counted. `all`: every class counts.
     */
    @get:Input
    abstract val missingClassesScope: Property<String>

    /** Category for jars that match no include, unless [skipUnclassified] is `true`. */
    @get:Input
    abstract val fallbackCategory: Property<String>

    /** When `true`, jars that match no category include are left out. */
    @get:Input
    abstract val skipUnclassified: Property<Boolean>

    /** The classifier from `vendorDistributor { classifier { ... } }`, or `null`. */
    @get:Internal
    var classifier: CategoryClassifier? = null

    /** The resolved module graph (JSON), read by `generateVendorIvyRepo` and `packageVendorDistribution`. */
    @get:OutputFile
    abstract val dependencyGraphFile: RegularFileProperty

    /** The detail logs, one file per part (`jars.log`, `identity.log`, `dependencies.log`, ...); none when not set. */
    @get:OutputDirectory
    @get:Optional
    abstract val logDir: DirectoryProperty

    /** Remembers what each jar references, so a jar whose content did not change is not read again. */
    @get:LocalState
    abstract val scanCacheDir: DirectoryProperty

    @get:Input abstract val strictDuplicates: Property<Boolean>

    init {
        strictDuplicates.convention(false)
        mavenExclude.convention("")
        mavenExcludeLicenses.convention("")
        scanCacheDir.convention(project.layout.buildDirectory.dir("vendor/scan-cache"))
        defaultOrg.convention("lv.brain.vendor")
        defaultVersion.convention("1.0.0")
        scanExcludes.convention(emptyList())
        fallbackCategory.convention("core")
        skipUnclassified.convention(false)
        compilePackages.convention(emptyList())
        compileVisibility.convention("package")
        jvmVersion.convention(JvmVersionPolicy.MAIN)
        jvmVersionOverrides.convention(emptyMap())
        dependencyExcludeClasses.convention(emptyList())
        dependencyExcludeJars.convention(emptyList())
        dependencyAdd.convention(emptyList())
        dependencyRemove.convention(emptyList())
        pomCheck.convention(POM_CHECK_OFF)
        missingClasses.convention(MISSING_WARN)
        jpmsCheck.convention(MISSING_WARN)
        missingClassesScope.convention(SCOPE_VENDOR)
        ignoreClasses.convention(emptyList())
        licenseAllow.convention(emptyList())
        licenseDeny.convention(emptyList())
        licenseUnknown.convention(MISSING_WARN)
    }

    private fun jvmVersionOf(inventory: List<JarMetadata>, logger: Logger): (JarMetadata, RawReferences) -> Int? {
        val overrides = jvmVersionOverrides.get()
        val known = inventory.flatMapTo(HashSet()) { listOf(it.moduleId, it.artifactId) }
        val unknown = overrides.keys.filter { it !in known }
        if (unknown.isNotEmpty()) {
            logger.warn("vendor.jvmVersion.<module>: no module is named {}; use the module names of module-dependencies.json", unknown.sorted().joinToString())
        }
        val mixed = java.util.TreeMap<String, String>()
        return { meta, raw ->
            val mode = overrides[meta.moduleId] ?: overrides[meta.artifactId] ?: jvmVersion.get()
            val versions = raw.javaVersions
            val selected = JvmVersionPolicy.select(versions, mode)
            val newest = versions.keys.maxOrNull()
            if (versions.size > 1 && mixed.put(meta.moduleId, "") == null) {
                val log: (String, Array<Any?>) -> Unit = if (selected != null && newest != null && selected < newest) {
                    { text, args -> logger.lifecycle(text, *args) }
                } else {
                    { text, args -> logger.info(text, *args) }
                }
                log(
                    "Vendor: {} has classes for several Java versions ({}); it declares {} ({}). " +
                        "Change it with vendor.jvmVersion.{}=main|lowest|highest|off|<version>",
                    arrayOf(
                        meta.moduleId, versions.entries.joinToString { "Java ${it.key}: ${it.value} class(es)" },
                        selected?.let { "Java $it" } ?: "no Java version", mode, meta.artifactId
                    )
                )
            }
            selected
        }
    }

    /**
     * Selects the jars, resolves their dependencies and writes [dependencyGraphFile], with the details of each step in
     * a file of [logDir]; the build log ends with where they are, also when the task fails.
     */
    @TaskAction
    fun resolveDependencies() {
        val logs = VendorLogs(logDir.orNull?.asFile, logger, "resolveVendorModules")
        try {
            resolve(logs)
        } finally {
            logs.announce()
        }
    }

    private fun resolve(logs: VendorLogs) {
        val rootDir = vendorDir.get().asFile
        val rules = categoryRules.get()
        val report = ModuleGraphReport(logs.logger(VendorLogs.JARS))
        val graphReport = ModuleGraphReport(logs.logger(VendorLogs.DEPENDENCIES))
        val selection = VendorJarScanner.selectJars(
            vendorRoot = rootDir,
            rules = rules,
            classifier = classifier,
            fallbackCategory = if (skipUnclassified.get()) null else fallbackCategory.get(),
            scanExcludes = scanExcludes.get()
        )
        report.selection(rules, selection, fallbackCategory.get())

        if (selection.jars.isEmpty()) {
            ModuleGraphJson.write(dependencyGraphFile.get().asFile, ModuleGraphJson.empty(selection.skipped.size, compilePackages.get()))
            return
        }

        val identities = identitiesFile.orNull?.asFile?.let(JarIdentities::read).orEmpty()
        val inventory = VendorInventory.build(selection, defaultOrg.get(), defaultVersion.get(), groupRules.get(), logs.logger(VendorLogs.IDENTITY), identities, RecognitionEngine.MavenExclusions(mavenExclude.get(), mavenExcludeLicenses.get()), strictDuplicates.get())
        val classExcludes = ClassExcludes(dependencyExcludeClasses.get() + ignoreClasses.get())
        val versionExcludes = ClassExcludes(ignoreClasses.get())
        val jarExcludes = JarExcludes(dependencyExcludeJars.get(), rootDir.name)
        val ignoredJars: Set<String> = inventory
            .filter { jarExcludes.excludes(it.file.relativeTo(rootDir).invariantSeparatorsPath) }
            .mapTo(LinkedHashSet()) { it.moduleId }
        val checks = VendorJarChecks(inventory, ignoredJars, logs.logger(VendorLogs.CHECKS), VendorProblems(problemsApi))
        checks.reportIdentities(rootDir, defaultOrg.get(), groupRules.get(), identifyRepository.orNull, logs.logger(VendorLogs.IDENTITY))

        val cache = JarScanCache(scanCacheDir.orNull?.asFile)
        val references = ConcurrentHashMap<String, RawReferences>()
        fun referencesOf(meta: JarMetadata): RawReferences =
            references[meta.moduleId] ?: cache.references(meta.file, meta.contentKey, meta.definedClasses)
                .let { raw -> if (versionExcludes.isEmpty) raw else raw.withoutClassVersions { synchronized(versionExcludes) { versionExcludes.excludes(it) } } }
                .also { references.putIfAbsent(meta.moduleId, it) }

        val graph = ModuleGraphBuilder(inventory, ignoredJars, classExcludes, ::referencesOf, logs.logger(VendorLogs.DEPENDENCIES))
        inventory.parallelStream().forEach { referencesOf(it) }
        graph.reportSharedClasses()
        graph.collectEdges()

        val compileReasons = graph.classifyCompileJars(compilePackages.get(), ApiVisibility.parse(compileVisibility.get()))
        val addedByHand = graph.applyOverrides(dependencyAdd.get(), dependencyRemove.get())
        val pomFindings = if (pomCheck.get() != POM_CHECK_OFF) graph.checkPoms(pomCheck.get() == POM_CHECK_ADD, addedByHand) else null
        if (pomCheck.get() == POM_CHECK_FAIL && !pomFindings.isNullOrEmpty()) {
            throw GradleException(
                "Vendor pom check: ${pomFindings.size} dependency(ies) used by the code of jars with a pom.xml are not in " +
                    "the pom.xml (vendor.strict). Add them with vendor.dependencies.add, set vendor.pomCheck=add, or add pom to vendor.checks.off."
            )
        }
        val licenses = checks.checkLicenses(LicensePolicy(licenseAllow.get(), licenseDeny.get(), licenseUnknown.get()))
        val jpms = if (jpmsCheck.get() != MISSING_OFF) checks.checkModulePath(jpmsCheck.get()) else null
        val missing = if (missingClasses.get() != MISSING_OFF) {
            checks.findMissingClasses(classExcludes, ::referencesOf, missingClasses.get(), missingClassesScope.get())
        } else null
        cache.prune()
        logger.info("Vendor scan cache: {} jar(s) read, {} reused", cache.scanned.get(), cache.reused.get())
        report.excludes(classExcludes, jarExcludes, ignoredJars)

        val (acyclicEdges, brokenCycles) = DependencyCycles.breakCycles(graph.edges, graph.strength)
        graphReport.brokenCycles(brokenCycles, graph.evidence)
        val topologicalOrder = DependencyCycles.topologicalSort(acyclicEdges)
        val reduction = DependencyReduction.reduce(acyclicEdges, topologicalOrder)
        graphReport.redundantEdges(reduction, acyclicEdges)
        val apiEdges: Map<String, LinkedHashSet<String>>? = compileReasons?.let { compile ->
            val contracted = DependencyReduction.contract(acyclicEdges, compile.keys)
            DependencyReduction.reduce(contracted, topologicalOrder.filter { it in compile }).edges
        }

        val modules = ModuleGraphJson.modules(
            ModuleGraphJson.Graph(
                topologicalOrder, inventory.associateBy { it.moduleId }, reduction.edges, apiEdges, compileReasons,
                jvmVersionOf(inventory, logs.logger(VendorLogs.CHECKS))
            ),
            graph, rootDir, ::referencesOf
        )
        ModuleGraphJson.write(
            dependencyGraphFile.get().asFile,
            mapOf(
                "schemaVersion" to 1,
                "moduleCount" to modules.size,
                "skippedJarCount" to selection.skipped.size,
                "topologicalOrder" to topologicalOrder,
                "compileSplit" to (compileReasons != null),
                "compilePackages" to compilePackages.get(),
                "compileVisibility" to compileVisibility.get(),
                "jvmVersion" to jvmVersion.get(),
                "dependencyExcludes" to mapOf(
                    "classes" to dependencyExcludeClasses.get(),
                    "jars" to dependencyExcludeJars.get(),
                    "ignoredJars" to ignoredJars.toList()
                ),
                "modules" to modules,
                "pomCheck" to pomFindings,
                "missingClasses" to missing,
                "jpms" to jpms,
                "licensePolicy" to licenses,
                "sharedClasses" to ModuleGraphJson.sharedClasses(graph.sharedClassGroups()),
                "redundantEdges" to reduction.redundant.map { mapOf("from" to it.from, "to" to it.to, "via" to it.via) },
                "brokenCycles" to ModuleGraphJson.brokenCycles(brokenCycles, graph.evidence)
            )
        )
        logs.text(VendorLogs.DEPENDENCY_MAP, DependencyMapText.render(modules, brokenCycles.size, reduction.redundant.size))
    }
}
