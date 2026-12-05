/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.consumer

import groovy.json.JsonOutput
import lv.brain.gradle.distributor.ApiVisibility
import lv.brain.gradle.distributor.ClassReferenceCollector
import lv.brain.gradle.distributor.JarScanCache
import lv.brain.gradle.distributor.RawReferences
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.plugins.JavaBasePlugin
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.LocalState
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.util.TreeMap
import java.util.TreeSet
import java.util.jar.JarFile

/** A jar of a resolved classpath with the module it belongs to (`group:name:version`, or the file name). */
internal data class ClasspathJar(val file: File, val coordinates: String, val vendor: Boolean)

/** Why a vendor jar is needed to compile a source set. */
internal data class NeededJar(val jar: ClasspathJar, val direct: Boolean, val reason: String)

/** What [VendorDependencyAnalysis.analyze] found. */
internal data class VendorDependencyResult(
    val needed: List<NeededJar>,
    val usedPackages: Set<String>,
    val compileClasspath: Set<String>,
    val vendorJarCount: Int,
    val entryPackages: Set<String> = usedPackages
) {
    /** Needed for compiling, but only on the runtime classpath. */
    val missing: List<NeededJar> get() = needed.filter { it.jar.coordinates !in compileClasspath }

    /** Vendor jars on the compile classpath that the code does not need for compiling. */
    fun unused(compileJars: List<ClasspathJar>): List<ClasspathJar> {
        val neededIds = needed.mapTo(HashSet()) { it.jar.coordinates }
        return compileJars.filter { it.vendor && it.coordinates !in neededIds }.distinctBy { it.coordinates }.sortedBy { it.coordinates }
    }

    /**
     * The fewest package prefixes that cover [entryPackages] (the packages of the used vendor classes that the API of
     * the other used classes does not bring in already), a starting point for `vendor.compilePackages`.
     */
    val suggestedCompilePackages: List<String>
        get() {
            val sorted = entryPackages.sorted()
            val result = ArrayList<String>()
            for (pkg in sorted) if (result.none { pkg == it || pkg.startsWith("$it.") }) result += pkg
            return result
        }
}

/**
 * Works out which vendor jars the compiled classes of a source set need on the compile classpath: the jars of the
 * vendor classes the code uses, and the jars of every class the API of those classes exposes (supertypes and the types
 * in signatures, followed class by class up to the chosen visibility).
 */
internal object VendorDependencyAnalysis {
    fun analyze(
        classesDirs: Collection<File>,
        runtimeJars: List<ClasspathJar>,
        compileJars: List<ClasspathJar>,
        visibility: Int,
        cache: JarScanCache
    ): VendorDependencyResult {
        val vendorJars = runtimeJars.filter { it.vendor }.distinctBy { it.file }
        val owners = HashMap<String, ClasspathJar>()
        val classesByJar = HashMap<File, Set<String>>()
        for (jar in vendorJars) {
            val classes = classNames(jar.file)
            classesByJar[jar.file] = classes
            classes.forEach { owners.putIfAbsent(it, jar) }
        }

        val own = HashSet<String>()
        val classFiles = classesDirs.filter { it.isDirectory }.flatMap { dir ->
            dir.walkTopDown().filter { it.isFile && it.name.endsWith(".class") && it.name != "module-info.class" }
                .map { it.relativeTo(dir).invariantSeparatorsPath.removeSuffix(".class") to it }.toList()
        }
        classFiles.forEach { own += it.first }
        val collector = ClassReferenceCollector(own)
        for ((name, file) in classFiles) file.inputStream().use { collector.read(name, it) }
        val consumer = collector.result("")

        val needed = LinkedHashMap<File, NeededJar>()
        val usedPackages = TreeSet<String>()
        val visited = HashSet<String>()
        val queue = ArrayDeque<String>()
        val firstUse = TreeMap<String, String>()
        for ((fromClass, targets) in consumer.body) {
            for (target in targets) {
                if (target !in owners) continue
                firstUse.putIfAbsent(target, fromClass)
            }
        }
        for ((target, fromClass) in firstUse) {
            val jar = owners.getValue(target)
            usedPackages += target.substringBeforeLast('/', "").replace('/', '.')
            needed.putIfAbsent(jar.file, NeededJar(jar, true, "${fromClass.replace('/', '.')} uses ${target.replace('/', '.')}"))
            if (visited.add(target)) queue.addLast(target)
        }

        val reachedByApi = HashSet<String>()
        val references = HashMap<File, RawReferences>()
        val levelName = ApiVisibility.name(visibility)
        while (queue.isNotEmpty()) {
            val cls = queue.removeFirst()
            val jar = owners[cls] ?: continue
            val raw = references.getOrPut(jar.file) {
                cache.references(jar.file, "${jar.file.length()}-${jar.file.lastModified()}-${jar.file.name}", classesByJar.getValue(jar.file))
            }
            for (target in raw.signatureTargets(cls, visibility)) {
                val owner = owners[target] ?: continue
                reachedByApi += target
                if (owner.file != jar.file && owner.file !in needed) {
                    needed[owner.file] = NeededJar(owner, false, "$levelName API of ${cls.replace('/', '.')} uses ${target.replace('/', '.')}")
                }
                if (visited.add(target)) queue.addLast(target)
            }
        }
        cache.prune()

        return VendorDependencyResult(
            needed.values.sortedWith(compareByDescending<NeededJar> { it.direct }.thenBy { it.jar.coordinates }),
            usedPackages,
            compileJars.mapTo(HashSet()) { it.coordinates },
            vendorJars.size,
            firstUse.keys.filter { it !in reachedByApi }.mapTo(TreeSet()) { it.substringBeforeLast('/', "").replace('/', '.') }
        )
    }

    private fun classNames(file: File): Set<String> = JarFile(file).use { jar ->
        jar.entries().asSequence()
            .filter { !it.isDirectory && it.name.endsWith(".class") && !it.name.startsWith("META-INF/") && it.name != "module-info.class" }
            .mapTo(HashSet()) { it.name.removeSuffix(".class") }
    }

    fun text(scope: String, visibility: Int, result: VendorDependencyResult, compileJars: List<ClasspathJar>): String = buildString {
        val unused = result.unused(compileJars)
        appendLine("Vendor dependencies of $scope (API visibility: ${ApiVisibility.name(visibility)})")
        appendLine()
        appendLine("Vendor jars the compile classpath needs: ${result.needed.size} of ${result.vendorJarCount} on the runtime classpath")
        for (jar in result.needed) {
            val marker = if (jar.jar.coordinates in result.compileClasspath) " " else "!"
            appendLine("  $marker ${jar.jar.coordinates}  [${if (jar.direct) "used" else "API"}] ${jar.reason}")
        }
        appendLine()
        appendLine("Vendor jars on the compile classpath that compiling does not need: ${unused.size}")
        unused.forEach { appendLine("    ${it.coordinates}") }
        if (result.missing.isNotEmpty()) {
            appendLine()
            appendLine("Needed but only on the runtime classpath (marked !): ${result.missing.size}")
            appendLine("  The vendor API exposes them; add a package of each to vendor.compilePackages of the distribution,")
            appendLine("  or declare them with compileOnly(vendor.module(...)).")
        }
        appendLine()
        appendLine("Packages of the vendor classes the code uses directly: ${result.usedPackages.size}")
        result.usedPackages.forEach { appendLine("    $it") }
        appendLine()
        appendLine("Suggested distributor setting (only these jars, plus what their API needs, are then compiled against):")
        appendLine("  vendor.compilePackages=${result.suggestedCompilePackages.joinToString(",")}")
    }

    fun json(scope: String, visibility: Int, result: VendorDependencyResult, compileJars: List<ClasspathJar>): String =
        JsonOutput.prettyPrint(
            JsonOutput.toJson(
                mapOf(
                    "scope" to scope,
                    "visibility" to ApiVisibility.name(visibility),
                    "vendorJarCount" to result.vendorJarCount,
                    "needed" to result.needed.map {
                        mapOf(
                            "module" to it.jar.coordinates,
                            "file" to it.jar.file.name,
                            "direct" to it.direct,
                            "onCompileClasspath" to (it.jar.coordinates in result.compileClasspath),
                            "reason" to it.reason
                        )
                    },
                    "notNeeded" to result.unused(compileJars).map { it.coordinates },
                    "usedPackages" to result.usedPackages.toList(),
                    "suggestedCompilePackages" to result.suggestedCompilePackages
                )
            )
        ) + "\n"
}

/**
 * The `analyze<SourceSet>VendorDependencies` task: which vendor jars the compiled code of a source set needs on the
 * compile classpath, and which vendor jars on it are not needed.
 *
 * It reads the compiled classes, finds the vendor classes they use, and follows the API of those classes (supertypes,
 * field, parameter, return and exception types of members up to `--visibility`) through every vendor jar of the runtime
 * classpath. The report (`build/reports/vendor-dependencies/<sourceSet>.txt` and `.json`) lists each needed jar with
 * the reason, the vendor jars compiling does not need, and a `vendor.compilePackages` value for the distributor.
 */
@DisableCachingByDefault(because = "Writes a report for people; quick to run")
abstract class AnalyzeVendorDependenciesTask : DefaultTask() {
    /** The compiled classes of the source set. */
    @get:Classpath
    abstract val classesDirs: ConfigurableFileCollection

    /** The jars of the runtime classpath of the source set. */
    @get:Classpath
    abstract val runtimeFiles: ConfigurableFileCollection

    /** The resolved artifacts of the runtime classpath, to name each jar by its module. */
    @get:Internal
    abstract val runtimeArtifacts: ListProperty<ResolvedArtifactResult>

    /** The resolved artifacts of the compile classpath. */
    @get:Internal
    abstract val compileArtifacts: ListProperty<ResolvedArtifactResult>

    /** The modules of the compile classpath, as an input. */
    @get:Input
    val compileModules: List<String>
        get() = compileArtifacts.get().map { coordinates(it) }.sorted()

    /** The unpacked vendor distributions: jars below them are vendor jars. */
    @get:Internal
    abstract val vendorRoots: ConfigurableFileCollection

    /** The paths of [vendorRoots], as an input. */
    @get:Input
    val vendorRootPaths: List<String>
        get() = vendorRoots.files.map { it.absolutePath }.sorted()

    /** `public`, `protected` (default), `package` or `private`: how hidden an API member may be and still be followed. */
    @get:Input
    abstract val visibility: Property<String>

    /** Names the source set in the report, e.g. `project ':app' (source set 'main')`. */
    @get:Input
    abstract val scope: Property<String>

    /** The file name of the report, without extension. */
    @get:Input
    abstract val reportName: Property<String>

    /** Where the `.txt` and `.json` reports go. */
    @get:OutputDirectory
    abstract val reportDir: DirectoryProperty

    /** Remembers what each vendor jar's API references. */
    @get:LocalState
    abstract val scanCacheDir: DirectoryProperty

    /** Sets [visibility] from the command line. */
    @Option(option = "visibility", description = "public, protected (default), package or private")
    fun visibilityOption(value: String) {
        visibility.set(value)
    }

    init {
        visibility.convention("protected")
    }

    /** Analyses the classes and writes the report. */
    @TaskAction
    fun analyze() {
        val level = ApiVisibility.parse(visibility.get(), "--visibility")
        val roots = vendorRoots.files.map { it.canonicalPath + File.separator }
        fun jars(artifacts: List<ResolvedArtifactResult>) = artifacts
            .filter { it.file.isFile && it.file.name.endsWith(".jar", ignoreCase = true) }
            .map { artifact ->
                ClasspathJar(artifact.file, coordinates(artifact), roots.any { artifact.file.canonicalPath.startsWith(it) })
            }
        val runtime = jars(runtimeArtifacts.get())
        val compile = jars(compileArtifacts.get())
        val result = VendorDependencyAnalysis.analyze(
            classesDirs.files, runtime, compile, level, JarScanCache(scanCacheDir.get().asFile)
        )
        val dir = reportDir.get().asFile.apply { mkdirs() }
        val text = VendorDependencyAnalysis.text(scope.get(), level, result, compile)
        File(dir, "${reportName.get()}.txt").writeText(text)
        File(dir, "${reportName.get()}.json").writeText(VendorDependencyAnalysis.json(scope.get(), level, result, compile))
        val unused = result.unused(compile)
        logger.lifecycle(
            "Vendor dependencies of {}: the code needs {} of {} vendor jar(s) to compile ({} used directly, {} through their " +
                "API); {} vendor jar(s) on the compile classpath are not needed, {} needed jar(s) are runtime only. Report: {}",
            scope.get(), result.needed.size, result.vendorJarCount, result.needed.count { it.direct },
            result.needed.count { !it.direct }, unused.size, result.missing.size, File(dir, "${reportName.get()}.txt")
        )
        logger.lifecycle("  suggested vendor.compilePackages={}", result.suggestedCompilePackages.joinToString(","))
    }

    private fun coordinates(artifact: ResolvedArtifactResult): String {
        val id = artifact.id.componentIdentifier
        return if (id is ModuleComponentIdentifier) "${id.group}:${id.module}:${id.version}" else artifact.file.name
    }
}

internal object VendorDependencyAnalysisTasks {
    fun register(project: Project, ctx: ResolvedVendorContext) {
        project.plugins.withType(JavaBasePlugin::class.java) {
            project.extensions.getByType(JavaPluginExtension::class.java).sourceSets.configureEach {
                val sourceSet = this
                val taskName = sourceSet.getTaskName("analyze", "vendorDependencies")
                if (project.tasks.names.contains(taskName)) return@configureEach
                project.tasks.register(taskName, AnalyzeVendorDependenciesTask::class.java) {
                    group = "vendor"
                    description =
                        "Reports which vendor jars the compiled '${sourceSet.name}' classes need on the compile classpath."
                    classesDirs.from(sourceSet.output.classesDirs)
                    dependsOn(sourceSet.classesTaskName)
                    val runtime = project.configurations.named(sourceSet.runtimeClasspathConfigurationName)
                    val compile = project.configurations.named(sourceSet.compileClasspathConfigurationName)
                    runtimeFiles.from(runtime)
                    runtimeArtifacts.set(runtime.flatMap { it.incoming.artifacts.resolvedArtifacts }.map { it.toList() })
                    compileArtifacts.set(compile.flatMap { it.incoming.artifacts.resolvedArtifacts }.map { it.toList() })
                    vendorRoots.from(ctx.distributions.map { it.vendorHomeDir })
                    scope.set("${project.displayName} (source set '${sourceSet.name}')")
                    reportName.set(sourceSet.name)
                    reportDir.set(project.layout.buildDirectory.dir("reports/vendor-dependencies"))
                    scanCacheDir.set(project.layout.buildDirectory.dir("vendor/analysis-scan-cache"))
                }
            }
        }
    }
}
