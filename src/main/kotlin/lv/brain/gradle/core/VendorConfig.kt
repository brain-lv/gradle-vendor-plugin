/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import org.gradle.api.initialization.Settings
import java.io.File
import java.io.Serializable

/**
 * A `vendor.rule.<n>` entry: jars whose file name matches [regex] get the group [group].
 *
 * @property regex matched against the jar file name; group 1 is the module name, group 2 the version.
 * @property group the group given to matching jars.
 * @property origin `open-source` for a public open-source library, `vendor-public` for vendor code that is published in a
 *   public repository, `vendor-private` for vendor code that is not, or `null` when not said.
 */
data class GroupRule(
    val regex: Regex,
    val group: String,
    val origin: String? = null
) : Serializable {
    companion object {
        /** A public open-source library. */
        const val OPEN_SOURCE = "open-source"

        /** Vendor code that the vendor also publishes in a public repository. */
        const val VENDOR_PUBLIC = "vendor-public"

        /** Vendor code that is not published anywhere. */
        const val VENDOR_PRIVATE = "vendor-private"

        /** The allowed values of [origin]. */
        val ORIGINS = setOf(OPEN_SOURCE, VENDOR_PUBLIC, VENDOR_PRIVATE)

        /** Short forms accepted for [origin]. */
        val ORIGIN_ALIASES = mapOf("oss" to OPEN_SOURCE, "vendor" to VENDOR_PRIVATE)

        /** The origins whose jars can be found in a public Maven repository. */
        val PUBLISHED_ORIGINS = setOf(OPEN_SOURCE, VENDOR_PUBLIC)

        /** Reads `<regex> -> <group>` or `<regex> -> <group> open-source|vendor-public|vendor-private`. */
        fun parse(key: String, raw: String): GroupRule {
            val parts = raw.split("->", limit = 2).map { it.trim() }
            require(parts.size == 2 && parts[1].isNotEmpty()) {
                "Invalid rule '$key=$raw'. Expected format: <regex> -> <group> [open-source|vendor-public|vendor-private]"
            }
            val target = parts[1].split(Regex("\\s+"))
            val origin = target.getOrNull(1)?.lowercase()?.let { ORIGIN_ALIASES[it] ?: it }
            require(target.size <= 2 && (origin == null || origin in ORIGINS)) {
                "Invalid rule '$key=$raw': after the group only open-source (a public open-source library), vendor-public " +
                    "(vendor code published in a public repository) or vendor-private (vendor code that is not published) may follow."
            }
            return GroupRule(Regex(parts[0]), target[0], origin)
        }
    }
}

/**
 * The include patterns of one category, from `category("<name>") { include(...) }` or `vendor.category.<name>`.
 *
 * @property category the category name.
 * @property patterns Ant-style patterns relative to the vendor directory.
 */
data class CategoryRule(
    val category: String,
    val patterns: List<String>
) : Serializable {
    @Transient
    private var compiled: Pair<String?, List<Regex>>? = null

    /**
     * Whether this category takes every jar (`**`): it is matched only after every other category, so a catch-all such
     * as `vendor.category.misc=**` collects what the others leave.
     */
    val catchAll: Boolean get() = patterns.isNotEmpty() && patterns.all { isCatchAll(it) }

    companion object {
        private val CATCH_ALL = setOf("**", "**/*", "**/*.jar", "*", "*.jar")

        internal fun isCatchAll(pattern: String): Boolean = pattern.trim().replace('\\', '/').trimStart('/') in CATCH_ALL
    }

    /**
     * Whether a jar belongs to this category.
     *
     * @param relativeUnixPath the jar path relative to the vendor directory, with `/` separators.
     * @param vendorDirName the name of the vendor directory; a pattern may start with it.
     */
    fun matches(relativeUnixPath: String, vendorDirName: String? = null): Boolean {
        val path = relativeUnixPath.replace('\\', '/').trimStart('/')
        return regexes(vendorDirName).any { it.matches(path) }
    }

    private fun regexes(vendorDirName: String?): List<Regex> {
        compiled?.let { (name, regexes) -> if (name == vendorDirName) return regexes }
        val fresh = patterns.flatMap { PathPatterns.compile(it, vendorDirName) }
        compiled = vendorDirName to fresh
        return fresh
    }
}

/**
 * Reads `vendor.*` keys, first match wins: a typed property of the settings block ([overrides]), `-P`, `-D`, the
 * environment variable, the `property(...)` entries of the settings block ([extra]), `vendor.local.properties`,
 * `vendor.properties`.
 *
 * Deprecated keys that are read are collected in [warnings].
 *
 * @param dslNames the settings block names of the [overrides] keys, for the warnings.
 */
internal class VendorPropertySource(
    private val settings: Settings,
    extra: Map<String, String> = emptyMap(),
    private val overrides: Map<String, String> = emptyMap(),
    private val dslNames: Map<String, String> = emptyMap()
) {
    val rootDir: File = settings.rootDir
    private val fileProps = linkedMapOf<String, String>()

    /** Deprecation warnings of the keys read so far, without repeats. */
    val warnings = linkedSetOf<String>()

    init {
        loadRawProperties(File(rootDir, "vendor.properties"), fileProps)
        loadRawProperties(File(rootDir, "vendor.local.properties"), fileProps)
        extra.forEach { (key, value) -> fileProps[key.trim()] = value.trim() }
    }

    fun get(key: String, envKey: String? = null): String? {
        overrides[key]?.let { return it.trim() }
        val providers = settings.providers
        val gradleProp = providers.gradleProperty(key).orNull
        if (!gradleProp.isNullOrBlank()) return gradleProp.trim()

        val sysProp = providers.systemProperty(key).orNull
        if (!sysProp.isNullOrBlank()) return sysProp.trim()

        if (envKey != null) {
            val envVal = providers.environmentVariable(envKey).orNull
            if (!envVal.isNullOrBlank()) return envVal.trim()
        }

        return fileProps[key]?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** [get] of a deprecated key: a value found adds its deprecation warning. */
    fun deprecated(key: String, envKey: String? = null): String? =
        get(key, envKey)?.also {
            val dsl = dslNames[key]
            warnings += if (dsl != null && key in overrides) {
                "vendorDistributor.$dsl is deprecated and will be removed in a later version; use ${VendorKeys.find(key)!!.replacedBy} instead."
            } else VendorKeys.deprecation(key)
        }

    fun requireVersion(): String =
        get("vendor.version", "VENDOR_VERSION")
            ?: error("Missing required 'vendor.version' in vendor.properties, vendor.local.properties, or -Pvendor.version")

    fun defaultGroup(): String =
        get("vendor.defaultGroup") ?: "lv.brain.vendor"

    fun gitExclude(): Boolean = VendorKeys.parseBoolean(get("vendor.gitExclude", "VENDOR_GIT_EXCLUDE"), "vendor.gitExclude", true)

    fun strict(): Boolean = VendorKeys.parseBoolean(get(VendorKeys.STRICT, "VENDOR_STRICT"), VendorKeys.STRICT, false)

    fun checksOff(): List<String> = VendorKeys.parseChecksOff(get(VendorKeys.CHECKS_OFF, "VENDOR_CHECKS_OFF"))

    fun resolvePath(rawPath: String): File {
        val f = File(rawPath)
        return if (f.isAbsolute) f else File(rootDir, rawPath).canonicalFile
    }

    /** The keys of the files and of the settings block. */
    fun allFilePropertyKeys(): Set<String> = fileProps.keys + overrides.keys

    fun rawFileProperty(key: String): String? = (overrides[key] ?: fileProps[key])?.trim()

    /** Checks the keys of the files and the settings block against [VendorKeys]; adds the warnings to [warnings]. */
    fun checkKeys(side: KeySide, distributionNames: Collection<String> = emptyList()) {
        warnings += VendorKeys.check(fileProps.keys, side, distributionNames)
    }

    private fun loadRawProperties(file: File, target: MutableMap<String, String>) {
        if (!file.exists()) return
        file.readLines(Charsets.UTF_8).forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) return@forEach
            val sepIdx = line.indexOfFirst { it == '=' || it == ':' }
            if (sepIdx > 0) {
                val key = line.substring(0, sepIdx).trim()
                val value = line.substring(sepIdx + 1).trim()
                target[key] = value
            }
        }
    }
}

/**
 * The effective distributor configuration, available as `vendorDistributor.vendorConfig` in distributor projects.
 *
 * Deprecated keys are read into the fields they replaced, so the tasks see one set of values.
 *
 * @property version `vendor.version`: the version of the distribution and its bundles.
 * @property defaultGroup `vendor.defaultGroup`: base group of the bundles and of jars without coordinates.
 * @property defaultCategory the category of every jar when no category is declared (`core`), or of the deprecated
 *   `vendor.defaultCategory`.
 * @property vendorDir `vendor.dir`: the directory that holds the vendor jars.
 * @property slimJars `vendor.slimJars`: whether `-slim.jar` files are generated.
 * @property groupRules the `vendor.rule.<n>` entries.
 * @property categoryRules the category include patterns, from the DSL first and then from `vendor.category.<name>`.
 * @property defaultCategoryExplicit whether the deprecated `vendor.defaultCategory` was set; it then works as a catch-all
 *   category.
 * @property compilePackages `vendor.compilePackages`: package prefixes of the compile jars; empty means all jars.
 * @property compileVisibility `vendor.compileVisibility`: `public`, `protected` (default), `package` or `private`, the most
 *   hidden members of the compile package classes whose signatures put further jars on the compile classpath.
 * @property jvmVersion `vendor.jvmVersion`: the Java version a module declares when its classes need different ones:
 *   `main` (the version most classes need, default), `lowest`, `highest`, `off` or a number.
 * @property jvmVersions `vendor.jvmVersion.<module>`: the same choice for single modules, by module name.
 * @property identify whether jars without Maven metadata are looked up by their SHA-1 and file name in a repository:
 *   `vendor.identify` is not `off`.
 * @property identifyUrl the repository of `vendor.identify`: `null` for Maven Central's search, an Artifactory URL, or
 *   `settings` until the settings plugin replaces it with the first Artifactory repository of `settings.gradle(.kts)`.
 * @property httpProxy `vendor.http.proxy`: `host:port` of the HTTP proxy for the requests of the distributor tasks.
 * @property httpProxyUser `vendor.http.proxyUser`: the user name for [httpProxy].
 * @property httpTrustCerts `vendor.http.trustCerts`: root certificates (PEM, DER, JKS, PKCS12) trusted in addition to the JDK's.
 * @property identifyUsername `vendor.identify.username`: the user name for [identifyUrl].
 * @property dependencyExcludeClasses the classes and packages of `vendor.dependencies.ignore`.
 * @property dependencyExcludeJars the jar paths of `vendor.dependencies.ignore`.
 * @property gitExclude `vendor.gitExclude`: whether local plugin files are kept out of Git.
 * @property patcher `vendor.patcher`: whether the numbered patches are applied before packaging. Defaults to `false`.
 * @property patchesDir `vendor.patchesDir`: the folder with the numbered patch files, `internal-patches` by default.
 * @property patchSourceDir the unpatched vendor folder when [patcher] is on; [vendorDir] is then the patched copy.
 * @property scanExcludes `vendor.exclude`: folders and files of the vendor directory that are never scanned or packaged.
 * @property zipInclude `vendor.zip.include`: files of the vendor directory packaged into the distribution. Defaults to all.
 * @property zipExclude files left out of the distribution ZIP only (the deprecated `vendor.zip.exclude`).
 * @property zipMode `vendor.zip`: `full` (default), `slim` or `both`, which distribution ZIPs are built.
 * @property slimZipInclude `vendor.zip.slimInclude`: further files packaged into the slim distribution. Defaults to none.
 * @property slimZipExclude files left out of the slim distribution only (the deprecated `vendor.slimZip.exclude`).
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
 * @property mavenCheckFailOn the findings of `verifyVendorAgainstMaven` that fail the build.
 * @property licensesAllow `vendor.licenses.allow`: licence patterns a jar may have (empty: any that is not denied).
 * @property licensesDeny `vendor.licenses.deny`: licence patterns no jar may have.
 * @property licensesUnknown `warn`, `fail` or `off` for jars without a known licence.
 */
data class DistributorVendorConfig(
    val version: String,
    val defaultGroup: String,
    val defaultCategory: String,
    val vendorDir: File,
    val slimJars: Boolean,
    val groupRules: List<GroupRule>,
    val categoryRules: List<CategoryRule>,
    val defaultCategoryExplicit: Boolean = false,
    val compilePackages: List<String> = emptyList(),
    val compileVisibility: String = "protected",
    val jvmVersion: String = "main",
    val jvmVersions: Map<String, String> = emptyMap(),
    val identify: Boolean = false,
    val identifyUrl: String? = null,
    val identifyUsername: String? = null,
    val httpProxy: String? = null,
    val httpProxyUser: String? = null,
    val httpTrustCerts: List<File> = emptyList(),
    val dependencyExcludeClasses: List<String> = emptyList(),
    val dependencyExcludeJars: List<String> = emptyList(),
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
    val licensesUnknown: String = "warn"
) {
    /** Whether `vendor-sdk-<version>-slim.zip` is built. */
    val slimZip: Boolean get() = zipMode != ZIP_FULL

    /** Whether `vendor-sdk-<version>.zip` is built. */
    val fullZip: Boolean get() = zipMode != ZIP_SLIM

    /**
     * The category rules the jars are matched against: [categoryRules], then a catch-all rule for the deprecated
     * `vendor.defaultCategory`.
     */
    fun effectiveCategoryRules(): List<CategoryRule> =
        if (defaultCategoryExplicit && categoryRules.none { it.category == defaultCategory && it.catchAll }) {
            categoryRules + CategoryRule(defaultCategory, listOf("**"))
        } else categoryRules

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
            val value = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return "protected"
            val normalized = if (value in setOf("package-private", "package-protected", "default")) "package" else value
            require(normalized in names) { "Invalid $key '$raw'. Use public, protected, package or private." }
            return normalized
        }

        internal fun missingClassesMode(raw: String, key: String): String = raw.trim().lowercase().also {
            require(it in setOf("warn", "fail", "off")) { "Invalid $key '$raw'. Use warn, fail or off." }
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

        /** Reads the configuration; [warn] gets the warnings about unknown and deprecated keys. */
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
         * @param dslNames the settings block names of the [overrides] keys.
         */
        internal fun load(
            settings: Settings,
            extra: Map<String, String>,
            overrides: Map<String, String> = emptyMap(),
            dslNames: Map<String, String> = emptyMap(),
            lenient: Boolean = false,
            warn: (String) -> Unit
        ): DistributorVendorConfig {
            if (!lenient) VendorSample.check(settings, VendorSample.Role.DISTRIBUTOR, extra.keys + overrides.keys)
            val src = VendorPropertySource(settings, extra, overrides, dslNames)
            src.checkKeys(KeySide.DISTRIBUTOR)

            val vendorDirPath = src.get("vendor.dir", "VENDOR_DIR") ?: "vendor"
            val explicitDefaultCategory = src.deprecated("vendor.defaultCategory")
            val defaultCategory = explicitDefaultCategory ?: "core"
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
            fun level(name: String, oldKey: String, default: String) = VendorKeys.checkLevel(
                name, strict, checksOff, src.deprecated(oldKey)?.let { missingClassesMode(it, oldKey) }, default
            )

            val (identify, identifyUrl) = identifyMode(src.get(Keys.IDENTIFY, "VENDOR_IDENTIFY"), Keys.IDENTIFY)
            val (ignoreClasses, ignoreJars) = splitIgnore(DependencyExcludes.parseList(src.get(Keys.DEPENDENCIES_IGNORE)))
            val zipMode = src.get(Keys.ZIP)?.let { zipMode(it, Keys.ZIP) }
                ?: src.deprecated("vendor.slimZip")?.let { if (VendorKeys.parseBoolean(it, "vendor.slimZip", false)) ZIP_BOTH else ZIP_FULL }
                ?: ZIP_FULL
            val pomCheck = src.get(Keys.POM_CHECK)?.let { pomCheckMode(it, Keys.POM_CHECK) } ?: "off"

            val config = DistributorVendorConfig(
                version = if (lenient) src.get("vendor.version", "VENDOR_VERSION").orEmpty() else src.requireVersion(),
                defaultGroup = src.defaultGroup(),
                defaultCategory = defaultCategory,
                vendorDir = src.resolvePath(vendorDirPath),
                slimJars = slimJars,
                groupRules = groupRules,
                categoryRules = categoryRules,
                defaultCategoryExplicit = explicitDefaultCategory != null,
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
                httpProxy = src.get("vendor.http.proxy", "VENDOR_HTTP_PROXY")?.also { VendorHttp.proxyAddress(it) },
                httpProxyUser = src.get("vendor.http.proxyUser", "VENDOR_HTTP_PROXY_USER"),
                httpTrustCerts = DependencyExcludes.parseList(src.get("vendor.http.trustCerts", "VENDOR_HTTP_TRUST_CERTS")).map { src.resolvePath(it) },
                dependencyExcludeClasses = (ignoreClasses + DependencyExcludes.parseClasses(src.deprecated("vendor.dependencyExcludeClasses"))).distinct(),
                dependencyExcludeJars = (ignoreJars + DependencyExcludes.parseJars(src.deprecated("vendor.dependencyExcludeJars"))).distinct(),
                gitExclude = src.gitExclude(),
                patcher = VendorKeys.parseBoolean(src.get("vendor.patcher"), "vendor.patcher", false),
                patchesDir = src.resolvePath(src.get("vendor.patchesDir") ?: "internal-patches"),
                scanExcludes = (ScanExcludes.parse(src.get(Keys.EXCLUDE)) + ScanExcludes.parse(src.deprecated("vendor.scanExcludes"))).distinct(),
                zipInclude = src.get("vendor.zip.include")?.let { DependencyExcludes.parseList(it) } ?: listOf("**"),
                zipExclude = DependencyExcludes.parseList(src.deprecated("vendor.zip.exclude")),
                zipMode = zipMode,
                slimZipInclude = DependencyExcludes.parseList(src.get(Keys.ZIP_SLIM_INCLUDE) ?: src.deprecated("vendor.slimZip.include")),
                slimZipExclude = DependencyExcludes.parseList(src.deprecated("vendor.slimZip.exclude")),
                dependencyAdd = DependencyOverrides.parse(src.get(Keys.DEPENDENCIES_ADD) ?: src.deprecated(Keys.DEPENDENCY_ADD), Keys.DEPENDENCIES_ADD),
                dependencyRemove = DependencyOverrides.parse(
                    src.get(Keys.DEPENDENCIES_REMOVE) ?: src.deprecated(Keys.DEPENDENCY_REMOVE), Keys.DEPENDENCIES_REMOVE
                ),
                strict = strict,
                checksOff = checksOff,
                pomCheck = pomLevel(pomCheck, strict, checksOff),
                missingClasses = level(VendorKeys.CHECK_MISSING_CLASSES, Keys.MISSING_CLASSES, "warn"),
                missingClassesScope = (src.get("vendor.missingClasses.scope") ?: "vendor").trim().lowercase().also {
                    require(it in setOf("vendor", "all")) { "Invalid vendor.missingClasses.scope '$it'. Use vendor or all." }
                },
                publishUrl = src.get("vendor.publish.url", "VENDOR_PUBLISH_URL"),
                publishUsername = src.get("vendor.publish.username", "VENDOR_PUBLISH_USERNAME"),
                diffBaseline = src.get("vendor.diff.baseline")?.let { src.resolvePath(it) },
                signingKeyFile = src.get("vendor.signing.key")?.let { src.resolvePath(it) },
                jpmsCheck = level(VendorKeys.CHECK_JPMS, Keys.JPMS_CHECK, "warn"),
                mavenCheckUrl = src.get("vendor.mavenCheck.url", "VENDOR_MAVEN_CHECK_URL") ?: "https://repo.maven.apache.org/maven2",
                mavenCheckFailOn = mavenFailOn(src.deprecated("vendor.mavenCheck.failOn"), strict, checksOff),
                licensesAllow = DependencyExcludes.parseList(src.get("vendor.licenses.allow")),
                licensesDeny = DependencyExcludes.parseList(src.get("vendor.licenses.deny")),
                licensesUnknown = level(VendorKeys.CHECK_LICENSES, Keys.LICENSES_UNKNOWN, "warn")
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

        internal fun mavenFailOn(old: String?, strict: Boolean, checksOff: Collection<String>): List<String> {
            if (old != null) {
                return DependencyExcludes.parseList(old).map { it.lowercase() }.also { values ->
                    val unknown = values - setOf("differs", "notfound", "dependencies", "licenses")
                    require(unknown.isEmpty()) {
                        "Invalid vendor.mavenCheck.failOn ${unknown.joinToString()}. Use differs, notfound, dependencies and/or licenses."
                    }
                }
            }
            return when (VendorKeys.checkLevel(VendorKeys.CHECK_MAVEN, strict, checksOff, null, "warn")) {
                "fail" -> STRICT_MAVEN_FAIL_ON
                else -> emptyList()
            }
        }
    }
}

/**
 * The effective consumer configuration, available as `vendor.vendorConfig` in consumer projects.
 *
 * @property version `vendor.version`: the distribution version to use.
 * @property defaultGroup `vendor.defaultGroup`: base group of the bundles.
 * @property distributionUrl `vendor.url`: download URL, `{version}` is replaced with [version].
 * @property allowInsecureProtocol `vendor.allowInsecureProtocol`: allows a plain `http://` URL.
 * @property localZipOverride `vendor.localZip`: a local distribution ZIP used instead of downloading.
 * @property localVendorDirOverride `vendor.localDir`: a local vendor folder used in place.
 * @property cacheMode `vendor.cacheMode`: `gradle` (`~/.gradle/caches/vendor-sdk`) or `project` (`.vendor/`).
 * @property authToken `vendor.authToken`: token for HTTP Basic authentication of the download.
 * @property clashCheck `vendor.clashCheck`: `auto`, `true` or `false`.
 * @property clashIgnore `vendor.clashIgnore`: `group:artifact` patterns the clash check skips.
 * @property gitExclude `vendor.gitExclude`: whether `vendor.local.properties` and `.vendor/` are kept out of Git.
 * @property sha256 `vendor.sha256`: the SHA-256 the distribution ZIP must have, checked before it is unpacked.
 * @property duplicateClasses `vendor.duplicateClasses`: `warn`, `fail` or `off` for classes that a vendor jar shares with
 *   another jar of the runtime classpath.
 * @property signingPublicKey `vendor.signing.publicKey`: the public key whose signature the distribution ZIP must carry.
 * @property name the name from `vendor.distributions`, or `null` for the default distribution.
 */
data class ConsumerVendorConfig(
    val version: String,
    val defaultGroup: String,
    val distributionUrl: String?,
    val allowInsecureProtocol: Boolean,
    val localZipOverride: File?,
    val localVendorDirOverride: File?,
    val cacheMode: String,
    val authToken: String?,
    val clashCheck: String = "auto",
    val clashIgnore: List<String> = emptyList(),
    val gitExclude: Boolean = true,
    val sha256: String? = null,
    val duplicateClasses: String = "warn",
    val signingPublicKey: String? = null,
    val name: String? = null
) {
    /** The name used in messages: `default` for the unnamed distribution. */
    val displayName: String get() = name ?: "default"
    companion object {
        private val RESERVED_NAMES = setOf(
            "default", "signing", "publish", "diff", "zip", "slimzip", "rule", "category", "local", "cache", "distributions"
        )
        private val NAME = Regex("[a-z][a-z0-9_-]*")

        /** The default distribution, or the first named one when only named distributions are configured. */
        fun load(settings: Settings): ConsumerVendorConfig = loadAll(settings).first()

        /**
         * Every distribution the build uses: the default one (`vendor.version`, `vendor.url`, ...) and each name of
         * `vendor.distributions` (`vendor.<name>.version`, `vendor.<name>.url`, ...).
         *
         * @param warn gets the warnings about unknown and deprecated keys.
         */
        fun loadAll(settings: Settings, warn: (String) -> Unit = {}): List<ConsumerVendorConfig> {
            VendorSample.check(settings, VendorSample.Role.CONSUMER)
            val src = VendorPropertySource(settings)
            val names = DependencyExcludes.parseList(src.get("vendor.distributions")).map { it.lowercase() }
            names.forEach { name ->
                require(NAME.matches(name) && name !in RESERVED_NAMES) {
                    "Invalid name '$name' in vendor.distributions. Use lower-case letters, digits, '-' and '_' " +
                        "(not ${RESERVED_NAMES.sorted().joinToString()})."
                }
            }
            require(names.size == names.distinct().size) { "vendor.distributions lists a name twice: ${names.joinToString()}" }
            src.checkKeys(KeySide.CONSUMER, names)

            val clashCheck = (src.get("vendor.clashCheck") ?: "auto").lowercase()
            require(clashCheck in setOf("auto", "true", "false")) {
                "Invalid vendor.clashCheck '$clashCheck'. Use auto, true or false."
            }
            val shared = ConsumerVendorConfig(
                version = "",
                defaultGroup = src.defaultGroup(),
                distributionUrl = null,
                allowInsecureProtocol = false,
                localZipOverride = null,
                localVendorDirOverride = null,
                cacheMode = src.get("vendor.cacheMode", "VENDOR_CACHE_MODE")
                    ?: src.deprecated("vendor.cache", "VENDOR_CACHE")
                    ?: "gradle",
                authToken = null,
                clashCheck = clashCheck,
                clashIgnore = src.get("vendor.clashIgnore")
                    ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                gitExclude = src.gitExclude(),
                duplicateClasses = VendorKeys.checkLevel(
                    VendorKeys.CHECK_DUPLICATE_CLASSES, src.strict(), src.checksOff(),
                    src.deprecated("vendor.duplicateClasses")?.let { DistributorVendorConfig.missingClassesMode(it, "vendor.duplicateClasses") },
                    "warn"
                )
            )

            val result = ArrayList<ConsumerVendorConfig>()
            if (names.isEmpty() || src.get("vendor.version", "VENDOR_VERSION") != null) result += distribution(src, null, shared)
            names.forEach { result += distribution(src, it, shared) }
            src.warnings.forEach(warn)
            return result
        }

        private fun distribution(src: VendorPropertySource, name: String?, shared: ConsumerVendorConfig): ConsumerVendorConfig {
            fun key(k: String) = if (name == null) "vendor.$k" else "vendor.$name.$k"
            fun env(k: String) = if (name == null) "VENDOR_$k" else "VENDOR_${name.uppercase().replace('-', '_')}_$k"
            fun get(k: String, envKey: String? = null) = src.get(key(k), envKey?.let(::env))

            val version = get("version", "VERSION")
                ?: error("Missing required '${key("version")}' in vendor.properties, vendor.local.properties, or -P${key("version")}")
            val distributionUrl = get("url", "URL")
            val allowInsecure = get("allowInsecureProtocol")?.toBooleanStrictOrNull()
                ?: (distributionUrl?.startsWith("http://", ignoreCase = true) == true)
            val publicKey = (get("signing.publicKey", "SIGNING_PUBLIC_KEY") ?: name?.let { src.get("vendor.signing.publicKey", "VENDOR_SIGNING_PUBLIC_KEY") })
                ?.let { VendorSignature.readKeyText(it, src::resolvePath) }
                ?.also { VendorSignature.publicKey(it) }
            return shared.copy(
                name = name,
                version = version,
                defaultGroup = get("defaultGroup") ?: shared.defaultGroup,
                distributionUrl = distributionUrl,
                allowInsecureProtocol = allowInsecure,
                localZipOverride = get("localZip", "LOCAL_ZIP")?.let { src.resolvePath(it) },
                localVendorDirOverride = get("localDir", "LOCAL_DIR")?.let { src.resolvePath(it) },
                authToken = get("authToken", "AUTH_TOKEN"),
                sha256 = get("sha256", "SHA256")?.trim()?.lowercase()?.also {
                    require(Regex("[0-9a-f]{64}").matches(it)) { "Invalid ${key("sha256")} '$it'. Use the 64 hex digits of the SHA-256." }
                },
                signingPublicKey = publicKey
            )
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
    const val ZIP = "vendor.zip"
    const val ZIP_SLIM_INCLUDE = "vendor.zip.slimInclude"
    const val DEPENDENCY_ADD = "vendor.dependencyAdd"
    const val DEPENDENCY_REMOVE = "vendor.dependencyRemove"
    const val POM_CHECK = "vendor.pomCheck"
    const val MISSING_CLASSES = "vendor.missingClasses"
    const val JPMS_CHECK = "vendor.jpmsCheck"
    const val LICENSES_UNKNOWN = "vendor.licenses.unknown"
}
