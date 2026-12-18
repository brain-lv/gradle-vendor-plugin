/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.core.CategoryRule
import lv.brain.gradle.core.DistributorVendorConfig
import lv.brain.gradle.core.VendorHttpSettings
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.TaskProvider
import java.io.File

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
            mavenExclude.set(project.provider { ext.vendorConfig.mavenExclude })
            mavenExcludeLicenses.set(project.provider { ext.vendorConfig.mavenExcludeLicenses })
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
            strictDuplicates.set(project.provider { ext.vendorConfig.strict })
            defaultOrg.set(project.provider { ext.vendorConfig.jarGroup })
            defaultVersion.set(project.provider { ext.vendorConfig.version })
            categoryRules.set(project.provider { ext.vendorConfig.categoryRules })
            groupRules.set(project.provider { ext.vendorConfig.groupRules })
            mavenExclude.set(project.provider { ext.vendorConfig.mavenExclude })
            mavenExcludeLicenses.set(project.provider { ext.vendorConfig.mavenExcludeLicenses })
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

        val verification = project.tasks.register("verifyVendorAgainstMaven", VerifyVendorAgainstMavenTask::class.java) {
            group = "vendor"
            description = "Checks the vendor jars and their dependencies against a Maven repository (Maven Central by default)."
            dependencyGraphFile.set(resolve.flatMap { it.dependencyGraphFile })
            this.vendorDir.set(vendorDir)
            repositoryUrl.set(project.provider { ext.vendorConfig.mavenCheckUrl })
            defaultGroup.set(project.provider { ext.vendorConfig.group })
            jarGroup.set(project.provider { ext.vendorConfig.jarGroup })
            distributionVersion.set(project.provider { ext.vendorConfig.version })
            mode.set(project.provider { ext.vendorConfig.verificationMode })
            allowances.set(project.provider { ext.vendorConfig.verificationAllow })
            offline.set(project.gradle.startParameter.isOffline)
            username.set(project.providers.gradleProperty("vendor.verify.username").orElse(project.providers.environmentVariable("VENDOR_VERIFY_USERNAME")))
            password.set(project.providers.gradleProperty("vendor.verify.password").orElse(project.providers.environmentVariable("VENDOR_VERIFY_PASSWORD")))
            failOn.set(project.provider { ext.vendorConfig.mavenCheckFailOn })
            licenseAllow.set(project.provider { ext.vendorConfig.licensesAllow })
            licenseDeny.set(project.provider { ext.vendorConfig.licensesDeny })
            reportDir.set(project.layout.buildDirectory.dir("reports/vendor-maven-check"))
            cacheDir.set(File(project.gradle.gradleUserHomeDir, "caches/vendor-maven"))
            configureHttp(http, project, ext)
        }

        project.tasks.withType(PackageVendorZipTask::class.java).configureEach { dependsOn(verification) }
        project.tasks.named("vendorReport", GenerateVendorReportTask::class.java) {
            verificationFile.set(verification.flatMap { it.reportDir.file("report.json") })
        }

        val verificationTask = verification
        val lock = project.layout.projectDirectory.file("vendor.lock.json")
        for (taskName in listOf("vendorDoctor", "vendorExplain", "writeVendorLock", "checkVendorLock")) {
            project.tasks.register(taskName, VendorReviewTask::class.java) {
                group = "vendor"
                graph.set(resolve.flatMap { it.dependencyGraphFile })
                lockFile.set(lock)
                sdkVersion.set(project.provider { ext.vendorConfig.version })
                bundleGroup.set(project.provider { ext.vendorConfig.group })
                slim.set(project.provider { ext.vendorConfig.slimJars })
                description = when (taskName) {
                    "vendorExplain" -> "Show identity, classpath and dependency evidence for --jar=<name>."
                    "writeVendorLock" -> "Write reviewed SDK decisions to vendor.lock.json."
                    "checkVendorLock" -> "Compare SDK decisions with vendor.lock.json."
                    else -> "Run delivery checks and suggest settings for the current SDK."
                }
                if (taskName == "vendorDoctor") {
                    dependsOn("vendorReport", INIT_TASK)
                    this.verification.set(verificationTask.flatMap { it.reportDir.file("report.json") })
                }
                if (taskName != "writeVendorLock") mustRunAfter("writeVendorLock")
            }
        }
        if (lock.asFile.exists()) {
            project.tasks.withType(PackageVendorZipTask::class.java).configureEach { dependsOn("checkVendorLock") }
        }

        project.tasks.register("generateVendorSigningKey", GenerateVendorSigningKeyTask::class.java) {
            group = "vendor"
            description = "Creates an Ed25519 key pair for signing the distribution (build/vendor-signing)."
            outputDir.set(project.layout.buildDirectory.dir("vendor-signing"))
        }

        for (taskName in listOf("diffVendorDistribution", "checkVendorCompatibility", "simulateVendorUpgrade")) {
            project.tasks.register(taskName, DiffVendorDistributionTask::class.java) {
                val directory = project.layout.projectDirectory
                project.providers.gradleProperty("vendor.extensions").orNull?.let { path ->
                    val target = directory.file(path).asFile
                    if (target.isDirectory) extensionsToCheck.from(project.fileTree(target) { include("**/*.jar") })
                    else extensionsToCheck.from(target)
                }
                patchReport.set(project.providers.gradleProperty("vendor.patchReport").map { directory.file(it) })
                failOnImpact.set(project.providers.gradleProperty("vendor.failOnImpact").map { it.toBooleanStrict() }.orElse(false))
                group = "vendor"
                description = "Compares the distribution with an earlier one (--baseline=<zip>); checks extension references when supplied."
                this.vendorDir.set(vendorDir)
                scanExcludes.set(project.provider { ext.vendorConfig.scanExcludes })
                scannedCategories.set(project.provider { ext.scannedCategories() })
                dependencyGraphFile.set(resolve.flatMap { it.dependencyGraphFile })
                baseline.convention(project.layout.file(project.provider { ext.vendorConfig.diffBaseline }))
                val folder = when (taskName) {
                    "simulateVendorUpgrade" -> "vendor-upgrade"
                    "checkVendorCompatibility" -> "vendor-compatibility"
                    else -> "vendor-diff"
                }
                reportDir.set(project.layout.buildDirectory.dir("reports/$folder"))
            }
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
