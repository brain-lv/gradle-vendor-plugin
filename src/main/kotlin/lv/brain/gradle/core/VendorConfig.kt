/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import org.gradle.api.initialization.Settings
import java.io.File
/**
 * The effective distributor configuration, available as `vendorDistributor.vendorConfig` in distributor projects.
 *
 * @property version `vendor.version`: the version of the distribution and its bundles.
 * @property group `vendor.group` (required): the group of the bundles (`<group>.bundle`) and of the distribution.
 * @property jarGroup `vendor.jarGroup` (required): base group of the jars whose group could not be recovered
 *   (`<jarGroup>.<category>`).
 * @property vendorDir `vendor.dir`: the directory that holds the vendor jars.
 * @property slimJars `vendor.slimJars`: whether `-slim.jar` files are generated.
 * @property groupRules the `vendor.rule.<n>` entries.
 * @property categoryRules the category include patterns, from the DSL first and then from `vendor.category.<name>`.
 * @property compilePackages `vendor.compilePackages`: package prefixes of the compile jars; empty means all jars.
 * @property compileVisibility `vendor.compileVisibility`: `public`, `protected`, `package` (default) or `private`, the most
 *   hidden members of the compile package classes whose signatures put further jars on the compile classpath.
 * @property jvmVersion `vendor.jvmVersion`: the Java version a module declares when its classes need different ones:
 *   `main` (the version most classes need, default), `lowest`, `highest`, `off` or a number.
 * @property jvmVersions `vendor.jvmVersion.<module>`: the same choice for single modules, by module name.
 * @property identify whether jars without Maven metadata are looked up by their SHA-1 and file name in a repository:
 *   `vendor.identify` is not `off`.
 * @property identifyUrl the repository of `vendor.identify`: `null` for Maven Central's search, an Artifactory URL, or
 *   `settings` until the settings plugin replaces it with the first Artifactory repository of `settings.gradle(.kts)`.
 * @property httpTrustCerts `vendor.http.trustCerts`: root certificates (PEM, DER, JKS, PKCS12) trusted in addition to the JDK's.
 * @property identifyUsername `vendor.identify.username`: the user name for [identifyUrl].
 * @property dependencyExcludeClasses the classes and packages of `vendor.dependencies.ignore`.
 * @property dependencyExcludeJars the jar paths of `vendor.dependencies.ignore`.
 * @property ignoreClasses the classes and packages of `vendor.ignore`: left out of the dependencies, the missing class
 *   check and the Java version of their jar.
 * @property gitExclude `vendor.gitExclude`: whether local plugin files are kept out of Git.
 * @property patcher `vendor.patcher`: whether the numbered patches are applied before packaging. Defaults to `false`.
 * @property patchesDir `vendor.patchesDir`: the folder with the numbered patch files, `internal-patches` by default.
 * @property patchSourceDir the unpatched vendor folder when [patcher] is on; [vendorDir] is then the patched copy.
 * @property scanExcludes `vendor.exclude`: folders and files of the vendor directory that are never scanned or packaged.
 * @property zipInclude `vendor.zip.include`: files of the vendor directory packaged into the distribution. Defaults to all.
 * @property zipExclude files left out of the distribution ZIP only (`distributionZip { exclude(...) }`).
 * @property zipMode `vendor.zip`: `full` (default), `slim` or `both`, which distribution ZIPs are built.
 * @property slimZipInclude `vendor.zip.slimInclude`: further files packaged into the slim distribution. Defaults to none.
 * @property slimZipExclude files left out of the slim distribution only (`slimDistributionZip { exclude(...) }`).
 * @property dependencyAdd `vendor.dependencies.add`: dependencies (`from->to` module names) added to the found ones.
 * @property dependencyRemove `vendor.dependencies.remove`: found dependencies (`from->to`) that are dropped.
 * @property strict `vendor.strict`: every check fails the build instead of warning.
 * @property checksOff `vendor.checks.off`: the checks that do not run.
 * @property pomCheck `vendor.pomCheck`: `off`, `warn` or `add`, whether jars with a `pom.xml` are also checked against
 *   their code and missing dependencies only reported or also added; `fail` under [strict]. Defaults to `off`.
 * @property missingClasses `warn`, `fail` or `off` for classes that are in no vendor jar and not in the JDK.
 * @property missingClassesScope `vendor.missingClasses.scope`: `vendor` (classes used by the vendor's own jars) or `all`.
 * @property publishUrl `vendor.publish.url`: the Maven repository that `publishVendorMavenRepository` uploads to.
 * @property publishUsername `vendor.publish.username`: the user name for [publishUrl].
 * @property diffBaseline `vendor.diff.baseline`: an earlier distribution ZIP that `diffVendorDistribution` compares with.
 * @property signingKeyFile `vendor.signing.key`: the private key file that signs the distribution ZIPs.
 * @property jpmsCheck `warn`, `fail` or `off` for vendor jars that would break on the Java module path.
 * @property mavenCheckUrl `vendor.mavenCheck.url`: the Maven repository `verifyVendorAgainstMaven` compares with.
 * @property mavenCheckFailOn the findings of `verifyVendorAgainstMaven` that fail the build: all of them under
 *   [strict] (unless `maven` is in [checksOff]), else none.
 * @property licensesAllow `vendor.licenses.allow`: licence patterns a jar may have (empty: any that is not denied).
 * @property licensesDeny `vendor.licenses.deny`: licence patterns no jar may have.
 * @property licensesUnknown `warn`, `fail` or `off` for jars without a known licence.
 */
data class DistributorVendorConfig(
    val version: String,
    val group: String,
    val vendorDir: File,
    val slimJars: Boolean,
    val groupRules: List<GroupRule>,
    val categoryRules: List<CategoryRule>,
    val compilePackages: List<String> = emptyList(),
    val compileVisibility: String = "package",
    val jvmVersion: String = "main",
    val jvmVersions: Map<String, String> = emptyMap(),
    val identify: Boolean = false,
    val identifyUrl: String? = null,
    val identifyUsername: String? = null,
    val httpTrustCerts: List<File> = emptyList(),
    val dependencyExcludeClasses: List<String> = emptyList(),
    val dependencyExcludeJars: List<String> = emptyList(),
    val ignoreClasses: List<String> = emptyList(),
    val gitExclude: Boolean = true,
    val patcher: Boolean = false,
    val patchesDir: File? = null,
    val patchSourceDir: File? = null,
    val scanExcludes: List<String> = emptyList(),
    val zipInclude: List<String> = listOf("**"),
    val zipExclude: List<String> = emptyList(),
    val zipMode: String = ZIP_FULL,
    val slimZipInclude: List<String> = emptyList(),
    val slimZipExclude: List<String> = emptyList(),
    val dependencyAdd: List<String> = emptyList(),
    val dependencyRemove: List<String> = emptyList(),
    val strict: Boolean = false,
    val checksOff: List<String> = emptyList(),
    val pomCheck: String = "off",
    val missingClasses: String = "warn",
    val missingClassesScope: String = "vendor",
    val publishUrl: String? = null,
    val publishUsername: String? = null,
    val diffBaseline: File? = null,
    val signingKeyFile: File? = null,
    val jpmsCheck: String = "warn",
    val mavenCheckUrl: String = "https://repo.maven.apache.org/maven2",
    val mavenCheckFailOn: List<String> = emptyList(),
    val licensesAllow: List<String> = emptyList(),
    val licensesDeny: List<String> = emptyList(),
    val licensesUnknown: String = "warn",
    val jarGroup: String = group,
    val verificationMode: String = "warn",
    val verificationAllow: String = "",
    val mavenExclude: String = "",
    val mavenExcludeLicenses: String = ""
) {
    /** Whether `vendor-sdk-<version>-slim.zip` is built. */
    val slimZip: Boolean get() = zipMode != ZIP_FULL

    /** Whether `vendor-sdk-<version>.zip` is built. */
    val fullZip: Boolean get() = zipMode != ZIP_SLIM

    companion object {
        const val ZIP_FULL = "full"
        const val ZIP_SLIM = "slim"
        const val ZIP_BOTH = "both"

        /** The findings of `verifyVendorAgainstMaven` that fail the build under `vendor.strict`. */
        val STRICT_MAVEN_FAIL_ON = listOf("differs", "dependencies", "licenses")

        internal fun pomCheckMode(raw: String, key: String): String = when (raw.trim().lowercase()) {
            "false", "off" -> "off"
            "true", "warn" -> "warn"
            "add" -> "add"
            "fail" -> "fail"
            else -> error("Invalid $key '$raw'. Use off, warn or add.")
        }

        internal fun compileVisibility(raw: String?, key: String): String {
            val names = listOf("public", "protected", "package", "private")
            val value = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return "package"
            val normalized = if (value in setOf("package-private", "package-protected", "default")) "package" else value
            require(normalized in names) { "Invalid $key '$raw'. Use public, protected, package or private." }
            return normalized
        }

        internal fun zipMode(raw: String?, key: String): String {
            val value = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return ZIP_FULL
            require(value in setOf(ZIP_FULL, ZIP_SLIM, ZIP_BOTH)) { "Invalid $key '$raw'. Use full, slim or both." }
            return value
        }

        /**
         * Reads `vendor.identify`: `off` (default, also `false`), `central` (also `true`), `settings`, or the URL of an
         * Artifactory. Returns whether it is on and the repository (`null` for Maven Central).
         */
        internal fun identifyMode(raw: String?, key: String): Pair<Boolean, String?> {
            val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return false to null
            return when (value.lowercase()) {
                "off", "false" -> false to null
                "central", "true", "on" -> true to null
                IDENTIFY_SETTINGS -> true to IDENTIFY_SETTINGS
                else -> {
                    require(Regex("^[A-Za-z][A-Za-z0-9+.-]*:.+").matches(value)) {
                        "Invalid $key '$raw'. Use off, central, settings or the URL of an Artifactory."
                    }
                    true to value
                }
            }
        }

        /** The `vendor.identify` value that takes the first Artifactory repository of `settings.gradle(.kts)`. */
        const val IDENTIFY_SETTINGS = "settings"

        /**
         * Splits `vendor.dependencies.ignore`: an entry with `/` or ending in `.jar` is a jar path, any other entry a class
         * or package.
         */
        internal fun splitIgnore(entries: List<String>): Pair<List<String>, List<String>> {
            val (jars, classes) = entries.partition { isJarEntry(it) }
            return classes.mapNotNull { DependencyExcludes.normalizeClass(it) }.distinct() to
                jars.mapNotNull { DependencyExcludes.normalizeJar(it) }.distinct()
        }

        internal fun isJarEntry(entry: String): Boolean {
            val value = entry.trim()
            return '/' in value || '\\' in value || value.endsWith(".jar", ignoreCase = true)
        }

        /** Reads the configuration; [warn] gets the warnings about unknown keys. */
        fun load(settings: Settings): DistributorVendorConfig = load(settings, emptyMap()) {}

        /**
         * The configuration of the files alone, read when the plugin is applied: the settings block can still set the
         * version, so a missing one is not an error yet, and no warnings are given.
         */
        internal fun loadFiles(settings: Settings): DistributorVendorConfig =
            load(settings, emptyMap(), lenient = true) {}

        /** The `vendor.identify` value of [config]: `off`, `central`, or the repository URL. */
        internal fun identifyValue(config: DistributorVendorConfig): String =
            if (!config.identify) "off" else config.identifyUrl ?: "central"

        /**
         * @param extra the `property(...)` entries of the settings block.
         * @param overrides the typed properties of the settings block that were set, as keys and values.
         */
        internal fun load(
            settings: Settings,
            extra: Map<String, String>,
            overrides: Map<String, String> = emptyMap(),
            lenient: Boolean = false,
            source: (VendorPropertySource) -> Unit = {},
            warn: (String) -> Unit
        ): DistributorVendorConfig {
            if (!lenient) VendorSample.check(settings, VendorSample.Role.DISTRIBUTOR, extra.keys + overrides.keys)
            val src = VendorPropertySource(settings, extra, overrides)
            source(src)
            src.checkKeys(KeySide.DISTRIBUTOR)

            val vendorDirPath = src.get("vendor.dir", "VENDOR_DIR") ?: "vendor"
            val slimJars = VendorKeys.parseBoolean(src.get("vendor.slimJars"), "vendor.slimJars", false)

            val groupRules = src.allFilePropertyKeys()
                .filter { it.startsWith(Keys.RULE) }
                .sorted()
                .mapNotNull { key ->
                    val raw = src.rawFileProperty(key)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    GroupRule.parse(key, raw)
                }

            val categoryRules = src.allFilePropertyKeys()
                .filter { it.startsWith(Keys.CATEGORY) }
                .sorted()
                .mapNotNull { key ->
                    val categoryName = key.removePrefix(Keys.CATEGORY).trim()
                    val rawPatterns = src.rawFileProperty(key)
                        ?.split(",")
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                    if (categoryName.isNotEmpty() && !rawPatterns.isNullOrEmpty()) {
                        CategoryRule(categoryName, rawPatterns)
                    } else null
                }

            val strict = src.strict()
            val checksOff = src.checksOff()
            fun level(name: String) = VendorKeys.checkLevel(name, strict, checksOff, "warn")

            val (identify, identifyUrl) = identifyMode(src.get(Keys.IDENTIFY, "VENDOR_IDENTIFY"), Keys.IDENTIFY)
            val (ignoreClasses, ignoreJars) = splitIgnore(DependencyExcludes.parseList(src.get(Keys.DEPENDENCIES_IGNORE)))
            val zipMode = zipMode(src.get(Keys.ZIP), Keys.ZIP)
            val pomCheck = src.get(Keys.POM_CHECK)?.let { pomCheckMode(it, Keys.POM_CHECK) } ?: "off"

            val config = DistributorVendorConfig(
                version = if (lenient) src.get("vendor.version", "VENDOR_VERSION").orEmpty() else src.requireVersion(),
                group = src.get(Keys.GROUP)?.trim().orEmpty(),
                jarGroup = src.get(Keys.JAR_GROUP)?.trim().orEmpty(),
                vendorDir = src.resolvePath(vendorDirPath),
                slimJars = slimJars,
                groupRules = groupRules,
                categoryRules = categoryRules,
                compilePackages = CompilePackages.parse(src.get("vendor.compilePackages")),
                compileVisibility = compileVisibility(src.get(Keys.COMPILE_VISIBILITY), Keys.COMPILE_VISIBILITY),
                jvmVersion = lv.brain.gradle.distributor.JvmVersionPolicy.normalize(src.get(Keys.JVM_VERSION), Keys.JVM_VERSION),
                jvmVersions = src.allFilePropertyKeys().filter { it.startsWith(Keys.JVM_VERSION + ".") }.sorted().associate { key ->
                    key.removePrefix(Keys.JVM_VERSION + ".") to
                        lv.brain.gradle.distributor.JvmVersionPolicy.normalize(src.rawFileProperty(key), key)
                }.filterKeys { it.isNotBlank() },
                identify = identify,
                identifyUrl = identifyUrl,
                identifyUsername = src.get("vendor.identify.username", "VENDOR_IDENTIFY_USERNAME"),
                httpTrustCerts = DependencyExcludes.parseList(src.get("vendor.http.trustCerts", "VENDOR_HTTP_TRUST_CERTS")).map { src.resolvePath(it) },
                dependencyExcludeClasses = ignoreClasses.distinct(),
                ignoreClasses = DependencyExcludes.parseClasses(src.get(Keys.IGNORE)),
                dependencyExcludeJars = ignoreJars.distinct(),
                gitExclude = src.gitExclude(),
                patcher = VendorKeys.parseBoolean(src.get("vendor.patcher"), "vendor.patcher", false),
                patchesDir = src.resolvePath(src.get("vendor.patchesDir") ?: "internal-patches"),
                scanExcludes = ScanExcludes.parse(src.get(Keys.EXCLUDE)).distinct(),
                zipInclude = src.get("vendor.zip.include")?.let { DependencyExcludes.parseList(it) } ?: listOf("**"),
                zipMode = zipMode,
                slimZipInclude = DependencyExcludes.parseList(src.get(Keys.ZIP_SLIM_INCLUDE)),
                dependencyAdd = DependencyOverrides.parse(src.get(Keys.DEPENDENCIES_ADD), Keys.DEPENDENCIES_ADD),
                dependencyRemove = DependencyOverrides.parse(src.get(Keys.DEPENDENCIES_REMOVE), Keys.DEPENDENCIES_REMOVE),
                strict = strict,
                checksOff = checksOff,
                pomCheck = pomLevel(pomCheck, strict, checksOff),
                missingClasses = level(VendorKeys.CHECK_MISSING_CLASSES),
                missingClassesScope = (src.get("vendor.missingClasses.scope") ?: "vendor").trim().lowercase().also {
                    require(it in setOf("vendor", "all")) { "Invalid vendor.missingClasses.scope '$it'. Use vendor or all." }
                },
                publishUrl = src.get("vendor.publish.url", "VENDOR_PUBLISH_URL"),
                publishUsername = src.get("vendor.publish.username", "VENDOR_PUBLISH_USERNAME"),
                diffBaseline = src.get("vendor.diff.baseline")?.let { src.resolvePath(it) },
                signingKeyFile = src.get("vendor.signing.key")?.let { src.resolvePath(it) },
                jpmsCheck = level(VendorKeys.CHECK_JPMS),
                verificationMode = src.get("vendor.verify.mode", "VENDOR_VERIFY_MODE")?.lowercase()
                    ?: when (level(VendorKeys.CHECK_MAVEN)) {
                        "fail" -> "strict"
                        "off" -> "off"
                        else -> "warn"
                    },
                mavenExcludeLicenses = src.get("vendor.maven.excludeLicenses", "VENDOR_MAVEN_EXCLUDE_LICENSES").orEmpty(),
                mavenExclude = src.get("vendor.maven.exclude", "VENDOR_MAVEN_EXCLUDE").orEmpty(),
                verificationAllow = src.get("vendor.verify.allow", "VENDOR_VERIFY_ALLOW").orEmpty(),
                mavenCheckUrl = src.get("vendor.verify.repository", "VENDOR_VERIFY_REPOSITORY")
                    ?: src.get("vendor.mavenCheck.url", "VENDOR_MAVEN_CHECK_URL") ?: "https://repo.maven.apache.org/maven2",
                mavenCheckFailOn = mavenFailOn(strict, checksOff),
                licensesAllow = DependencyExcludes.parseList(src.get("vendor.licenses.allow")),
                licensesDeny = DependencyExcludes.parseList(src.get("vendor.licenses.deny")),
                licensesUnknown = level(VendorKeys.CHECK_LICENSES)
            )
            src.warnings.forEach(warn)
            return config
        }

        /** `vendor.pomCheck` under `vendor.strict` and `vendor.checks.off`: `warn` becomes `fail`, `pom` turns it off. */
        internal fun pomLevel(mode: String, strict: Boolean, checksOff: Collection<String>): String = when {
            checksOff.any { it.equals(VendorKeys.CHECK_POM, ignoreCase = true) } -> "off"
            strict && mode == "warn" -> "fail"
            else -> mode
        }

        /** The findings of `verifyVendorAgainstMaven` that fail the build: all of them under `vendor.strict`, else none. */
        internal fun mavenFailOn(strict: Boolean, checksOff: Collection<String>): List<String> {
            return when (VendorKeys.checkLevel(VendorKeys.CHECK_MAVEN, strict, checksOff, "warn")) {
                "fail" -> STRICT_MAVEN_FAIL_ON
                else -> emptyList()
            }
        }
    }
}

object CompilePackages {
    fun normalize(raw: String): String? =
        raw.trim().replace('/', '.').removeSuffix("*").trim('.').takeIf { it.isNotEmpty() }

    fun parse(raw: String?): List<String> =
        raw?.split(',')?.mapNotNull { normalize(it) }?.distinct().orEmpty()

    fun internalPrefixes(prefixes: Collection<String>): List<String> =
        prefixes.mapNotNull { normalize(it) }.distinct().map { it.replace('.', '/') + "/" }
}

private object Keys {
    const val COMPILE_VISIBILITY = "vendor.compileVisibility"
    const val JVM_VERSION = "vendor.jvmVersion"
    const val IDENTIFY = "vendor.identify"
    const val CATEGORY = "vendor.category."
    const val RULE = "vendor.rule."
    const val DEPENDENCIES_IGNORE = "vendor.dependencies.ignore"
    const val DEPENDENCIES_ADD = "vendor.dependencies.add"
    const val DEPENDENCIES_REMOVE = "vendor.dependencies.remove"
    const val EXCLUDE = "vendor.exclude"
    const val IGNORE = "vendor.ignore"
    const val GROUP = "vendor.group"
    const val JAR_GROUP = "vendor.jarGroup"
    const val ZIP = "vendor.zip"
    const val ZIP_SLIM_INCLUDE = "vendor.zip.slimInclude"
    const val POM_CHECK = "vendor.pomCheck"
}
