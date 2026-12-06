/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.core.CategoryRule
import groovy.json.JsonSlurper
import lv.brain.gradle.core.GroupRule
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.repositories.MavenArtifactRepository
import org.gradle.api.artifacts.repositories.PasswordCredentials
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.initialization.Settings
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import lv.brain.gradle.core.VendorHttp
import lv.brain.gradle.core.VendorHttpSettings
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.logging.Logger
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import java.util.TreeMap

/**
 * Coordinates a repository gave a jar.
 *
 * @property source [JarIdentities.SHA1] when the repository holds exactly this file, [JarIdentities.NAME] when it holds
 *   a file of the same name (the vendor's copy differs, or the repository cannot search by checksum).
 */
internal data class FoundIdentity(val coordinates: JarCoordinates, val source: String, val repositoryPath: String? = null)

/**
 * The file `build/vendor/jar-identities.properties` that `identifyVendorJars` writes and `resolveVendorModules` reads:
 * `<sha1>=<group>:<name>:<version> <source>` for a jar the repository knows, `<sha1>=-` for one it does not.
 */
internal object JarIdentities {
    const val SHA1 = "sha1"
    const val NAME = "name"
    private const val UNKNOWN = "-"

    fun read(file: File): Map<String, FoundIdentity> {
        if (!file.isFile) return emptyMap()
        return entries(file).mapNotNull { (sha1, value) -> parse(value)?.let { sha1 to it } }.toMap()
    }

    /** Every entry, `null` for jars the repository does not know. */
    fun entries(file: File): Map<String, String> {
        if (!file.isFile) return emptyMap()
        val result = TreeMap<String, String>()
        file.readLines(Charsets.UTF_8).forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val index = trimmed.indexOf('=')
            if (index > 0) result[trimmed.substring(0, index).trim()] = trimmed.substring(index + 1).trim()
        }
        return result
    }

    fun parse(value: String): FoundIdentity? {
        if (value == UNKNOWN) return null
        val parts = value.split(Regex("\\s+"))
        val gav = parts[0].split(':')
        if (gav.size != 3 || gav.any { it.isEmpty() }) return null
        val source = parts.getOrNull(1)?.takeIf { it == SHA1 || it == NAME } ?: SHA1
        return FoundIdentity(JarCoordinates(gav[0], gav[1], gav[2]), source, parts.getOrNull(2))
    }

    fun format(found: FoundIdentity?): String =
        found?.let { "${it.coordinates.group}:${it.coordinates.name}:${it.coordinates.version} ${it.source}" + (it.repositoryPath?.let { p -> " $p" } ?: "") }
            ?: UNKNOWN

    fun write(file: File, repository: String, entries: Map<String, String>, names: Map<String, String>) {
        file.parentFile.mkdirs()
        file.writeText(buildString {
            appendLine("# Written by identifyVendorJars: the coordinates $repository gives the vendor jars, by their SHA-1.")
            appendLine("# <sha1>=<group>:<name>:<version> sha1|name [path]   (- when the repository does not know the jar)")
            for ((sha1, value) in entries.toSortedMap()) {
                names[sha1]?.let { appendLine("# $it") }
                appendLine("$sha1=$value")
            }
        })
    }

    fun sha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        file.inputStream().buffered(64 * 1024).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * `group:name:version` from a Maven repository path such as `org/acme/lib/9.1/lib-9.1.jar`, or `null` when the
     * path does not have the Maven layout.
     */
    fun fromMavenPath(path: String): JarCoordinates? {
        val segments = path.trim('/').split('/').filter { it.isNotEmpty() }
        if (segments.size < 4) return null
        val fileName = segments[segments.size - 1]
        val version = segments[segments.size - 2]
        val artifact = segments[segments.size - 3]
        if (!fileName.startsWith("$artifact-$version") || !fileName.endsWith(".jar")) return null
        return JarCoordinates(segments.dropLast(3).joinToString("."), artifact, version)
    }
}

/**
 * The repository `identifyVendorJars` searches, found in `settings.gradle(.kts)`.
 */
internal data class IdentifyRepository(val url: String, val username: String?, val password: String?) {
    companion object {
        const val MAVEN_CENTRAL_SEARCH = "https://search.maven.org"
        const val FROM_SETTINGS = "settings"

        /**
         * The first Maven repository of `dependencyResolutionManagement` or `pluginManagement` that is an Artifactory
         * (its URL has `/artifactory/` or a `jfrog.io` host), with its user name and password when it has them.
         */
        fun fromSettings(settings: Settings): IdentifyRepository? {
            val repositories = runCatching { settings.dependencyResolutionManagement.repositories.toList() }.getOrDefault(emptyList()) +
                runCatching { settings.pluginManagement.repositories.toList() }.getOrDefault(emptyList())
            for (repository in repositories.filterIsInstance<MavenArtifactRepository>()) {
                val url = runCatching { repository.url.toString() }.getOrNull() ?: continue
                if (!isArtifactory(url)) continue
                val credentials = runCatching { repository.getCredentials(PasswordCredentials::class.java) }.getOrNull()
                return IdentifyRepository(url, credentials?.username, credentials?.password)
            }
            return null
        }

        fun isArtifactory(url: String): Boolean {
            val uri = runCatching { URI(url) }.getOrNull() ?: return false
            return "/artifactory" in uri.path.orEmpty() || uri.host.orEmpty().endsWith(".jfrog.io")
        }

        /** The Artifactory base URL (up to and including `/artifactory`) of a repository URL. */
        fun artifactoryBase(url: String): String {
            val trimmed = url.trimEnd('/')
            val index = trimmed.indexOf("/artifactory")
            return if (index >= 0) trimmed.substring(0, index + "/artifactory".length) else "$trimmed/artifactory"
        }

    }
}

/** Searches one repository for a jar, by SHA-1 and by file name. */
internal interface JarSearch {
    val description: String
    fun bySha1(sha1: String): List<JarCoordinates>
    fun byFileName(fileName: String): List<JarCoordinates>
}

/** The Artifactory REST API: `api/search/checksum` and `api/search/artifact`. */
internal class ArtifactorySearch(url: String, private val http: SearchHttp) : JarSearch {
    private val base = IdentifyRepository.artifactoryBase(url)
    override val description: String = "Artifactory $base"

    override fun bySha1(sha1: String): List<JarCoordinates> = results("$base/api/search/checksum?sha1=$sha1")

    override fun byFileName(fileName: String): List<JarCoordinates> = results("$base/api/search/artifact?name=${encode(fileName)}")

    @Suppress("UNCHECKED_CAST")
    private fun results(uri: String): List<JarCoordinates> {
        val body = http.get(uri, ARTIFACTORY_JSON) ?: return emptyList()
        val parsed = JsonSlurper().parseText(body) as? Map<String, Any?> ?: return emptyList()
        val results = parsed["results"] as? List<Map<String, Any?>> ?: return emptyList()
        return results.mapNotNull { result ->
            val storage = (result["uri"] as? String)?.substringAfter("/api/storage/", "") ?: return@mapNotNull null
            JarIdentities.fromMavenPath(storage.substringAfter('/', ""))
        }.distinct()
    }

    private companion object {
        const val ARTIFACTORY_JSON = "application/json"
    }
}

/** The Maven Central search API (`search.maven.org/solrsearch`). */
internal class MavenCentralSearch(private val http: SearchHttp, url: String = IdentifyRepository.MAVEN_CENTRAL_SEARCH) : JarSearch {
    private val base = url.trimEnd('/')
    override val description: String = "Maven Central search ($base)"

    override fun bySha1(sha1: String): List<JarCoordinates> = docs("1:\"$sha1\"")

    override fun byFileName(fileName: String): List<JarCoordinates> {
        val (artifact, version) = VendorJarScanner.parseFileName(File(fileName))
        if (version == null) return emptyList()
        return docs("a:\"$artifact\" AND v:\"$version\"").filter { it.name == artifact && it.version == version }
    }

    @Suppress("UNCHECKED_CAST")
    private fun docs(query: String): List<JarCoordinates> {
        val body = http.get("$base/solrsearch/select?q=${encode(query)}&rows=20&wt=json", "application/json")
            ?: return emptyList()
        val parsed = JsonSlurper().parseText(body) as? Map<String, Any?> ?: return emptyList()
        val docs = (parsed["response"] as? Map<String, Any?>)?.get("docs") as? List<Map<String, Any?>> ?: return emptyList()
        return docs.mapNotNull { doc ->
            val group = doc["g"] as? String ?: return@mapNotNull null
            val artifact = doc["a"] as? String ?: return@mapNotNull null
            val version = (doc["v"] as? String) ?: (doc["latestVersion"] as? String) ?: return@mapNotNull null
            JarCoordinates(group, artifact, version)
        }.distinct()
    }
}

/** A small HTTP GET with optional authentication; a `file:` base is read from disk (used by the tests). */
internal class SearchHttp(
    private val username: String?,
    private val password: String?,
    private val clientFactory: () -> HttpClient = {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build()
    }
) {
    private val client: HttpClient by lazy { clientFactory() }

    fun get(uri: String, accept: String): String? {
        val target = URI(uri)
        if (target.scheme.equals("file", ignoreCase = true)) {
            val file = File(URI(uri.substringBefore('?')))
            val query = uri.substringAfter('?', "")
            val candidate = if (query.isEmpty()) file else File(file.path + "@" + query.replace(Regex("[^A-Za-z0-9._=-]"), "_"))
            return candidate.takeIf { it.isFile }?.readText()
        }
        val request = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(60)).header("Accept", accept).GET()
        authorization()?.let { request.header("Authorization", it) }
        val response = VendorHttp.send(client, request.build(), HttpResponse.BodyHandlers.ofString())
        return when (response.statusCode()) {
            200 -> response.body()
            404 -> null
            401, 403 -> throw GradleException(
                "HTTP ${response.statusCode()} for $target: the repository refused the search. Set vendor.identify.username " +
                    "and the Gradle property vendor.identify.password (or VENDOR_IDENTIFY_PASSWORD; a password alone is sent " +
                    "as a Bearer token), or give the repository credentials in settings.gradle(.kts)."
            )
            else -> error("HTTP ${response.statusCode()} for $target")
        }
    }

    private fun authorization(): String? {
        val secret = password?.takeIf { it.isNotEmpty() } ?: return null
        val user = username?.takeIf { it.isNotEmpty() }
            ?: return "Bearer $secret"
        return "Basic " + Base64.getEncoder().encodeToString("$user:$secret".toByteArray(StandardCharsets.UTF_8))
    }
}

private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8)

/**
 * The `identifyVendorJars` task (with `vendor.identify=true`): gives the vendor jars that carry no Maven metadata their
 * real coordinates by looking them up in a repository.
 *
 * Each such jar is first searched by its SHA-1: a hit means the repository holds exactly this file, which is the most
 * reliable identity there is. A jar without a hit is then searched by its file name, and gets the coordinates when all
 * hits agree on them. Manifests are often wrong (a product name as `Implementation-Title`, a placeholder group) and are
 * only used for jars the repository does not know.
 *
 * Jars that a `vendor.rule.<n>` matches are never sent: the rule decides. Earlier answers are kept in
 * [identitiesFile] and, for every build on this machine, in [cacheDir], so a jar is only looked up once; `--refresh`
 * asks again. For jars found by SHA-1 a warning suggests the `vendor.rule.<n>` lines that make the search unnecessary.
 */
@DisableCachingByDefault(because = "Asks a remote repository; the answers are kept in the output file")
abstract class IdentifyVendorJarsTask : DefaultTask() {
    /** The directory that holds the vendor jars. */
    @get:Internal
    abstract val vendorDir: DirectoryProperty

    /** Folders and files below [vendorDir] that are never scanned. */
    @get:Input
    abstract val scanExcludes: ListProperty<String>

    /**
     * When not empty, only the jars one of these categories takes are read and fingerprinted; jars outside every
     * category are ignored. Empty: every jar (a default category, or a custom classifier).
     */
    @get:Input
    abstract val scannedCategories: ListProperty<CategoryRule>

    /** The jars below [vendorDir]. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val vendorJars: FileTree
        get() = VendorJarScanner.jarTree(vendorDir, scanExcludes, scannedCategories)

    /** The detail log (`identify.log`); none when not set. */
    @get:OutputDirectory
    @get:Optional
    abstract val logDir: DirectoryProperty

    /** The `vendor.rule.<n>` entries: jars a rule marks `vendor-private` are not looked up. */
    @get:Input
    abstract val groupRules: ListProperty<GroupRule>

    /** The Artifactory (base or repository URL) or Maven Central search that is asked. */
    @get:Input
    abstract val repositoryUrl: Property<String>

    /** The user name for [repositoryUrl], or not set. */
    @get:Input
    @get:Optional
    abstract val username: Property<String>

    /** The password or token for [repositoryUrl], or not set. */
    @get:Internal
    abstract val password: Property<String>

    /** Extra root certificates for the requests, see [VendorHttpSettings]; the proxy is the JVM's. */
    @get:Nested
    abstract val http: VendorHttpSettings

    /**
     * The answers kept on this machine for every build (`~/.gradle/caches/vendor-identify`), see [IdentifyCache]; not set:
     * only [identitiesFile] is used.
     */
    @get:Internal
    abstract val cacheDir: DirectoryProperty

    /** `<sha1>=<group>:<name>:<version> sha1|name` per jar, read by `resolveVendorModules`. */
    @get:OutputFile
    abstract val identitiesFile: RegularFileProperty

    /** Asks the repository again for jars that were looked up before. */
    @get:Internal
    @set:Option(option = "refresh", description = "Looks up every jar again, also the ones answered before.")
    var refresh: Boolean = false

    init {
        scanExcludes.convention(emptyList())
        outputs.upToDateWhen { !(it as IdentifyVendorJarsTask).refresh }
    }

    /** Looks up the jars and writes [identitiesFile]; every jar and answer is also written to `identify.log` of [logDir]. */
    @TaskAction
    fun identify() {
        val logs = VendorLogs(logDir.orNull?.asFile, logger, "identifyVendorJars")
        try {
            identify(logs.logger(VendorLogs.IDENTIFY))
        } finally {
            logs.announce()
        }
    }

    private fun identify(log: Logger) {
        val root = vendorDir.get().asFile
        val out = identitiesFile.get().asFile
        val previous = if (refresh) emptyMap() else JarIdentities.entries(out)
        val http = SearchHttp(username.orNull, password.orNull) { http.client(Duration.ofSeconds(20)) }
        val url = repositoryUrl.get()
        val search: JarSearch = if (IdentifyRepository.isArtifactory(url)) ArtifactorySearch(url, http) else MavenCentralSearch(http, url)
        val rules = groupRules.get()
        val machineCache = IdentifyCache(cacheDir.orNull?.asFile, url)

        val entries = TreeMap<String, String>()
        val names = TreeMap<String, String>()
        var asked = 0
        var bySha1 = 0
        var byName = 0
        var errors = 0
        var skipped = 0
        var fromCache = 0
        for (jar in vendorJars.files.sortedBy { it.relativeTo(root).invariantSeparatorsPath }) {
            val relative = jar.relativeTo(root).invariantSeparatorsPath
            if (relative.startsWith("${VendorJarScanner.IVY_DIR_NAME}/")) continue
            val facts = VendorJarScanner.readFacts(jar)
            if (facts.pomProperties != null || facts.pomXmls.size == 1) {
                skipped++
                log.info("Vendor identify: {} not looked up, it carries its own Maven metadata", relative)
                continue
            }
            val rule = VendorJarScanner.matchingRule(jar, rules, facts.definedClasses)?.first
            if (rule != null) {
                skipped++
                log.info("Vendor identify: {} not looked up, vendor.rule {} -> {} names it", relative, rule.pattern, rule.group)
                continue
            }
            val sha1 = JarIdentities.sha1(jar)
            names[sha1] = relative
            if (sha1 in entries) continue
            val cached = previous[sha1] ?: machineCache.get(sha1)?.takeUnless { refresh }?.also { fromCache++ }
            if (cached != null) {
                entries[sha1] = cached
                log.info("Vendor identify: {} -> {} (known from an earlier search)", relative, cached)
                continue
            }
            asked++
            val found = try {
                lookup(search, sha1, jar.name)
            } catch (e: GradleException) {
                throw e
            } catch (e: Exception) {
                errors++
                log.warn("Vendor identify: {} could not be looked up in {}: {}", relative, search.description, e.message ?: e.javaClass.simpleName)
                continue
            }
            when (found?.source) {
                JarIdentities.SHA1 -> bySha1++
                JarIdentities.NAME -> byName++
            }
            entries[sha1] = JarIdentities.format(found)
            machineCache.put(sha1, JarIdentities.format(found))
            log.info("Vendor identify: {} -> {}", relative, JarIdentities.format(found))
        }
        machineCache.save()
        JarIdentities.write(out, search.description, entries, names)
        val known = entries.values.count { it != "-" }
        log.lifecycle(
            "Vendor identify ({}): {} jar(s) without Maven metadata, {} asked now ({} by SHA-1, {} by file name, {} error(s)), " +
                "{} from the cache of this machine; {} identified in total, {} not known there, {} skipped (own Maven " +
                "metadata or matched by a vendor.rule). Report: {}",
            search.description, entries.size, asked, bySha1, byName, errors, fromCache, known, entries.size - known, skipped, out
        )
        suggestRules(entries, names, rules.size, url, log)
    }

    /**
     * Warns about the jars found by SHA-1 and prints the `vendor.rule.<n>` lines that give them the same coordinates
     * without a search.
     */
    private fun suggestRules(entries: Map<String, String>, names: Map<String, String>, ruleCount: Int, url: String, log: Logger) {
        val found = entries.mapNotNull { (sha1, value) ->
            val identity = JarIdentities.parse(value)?.takeIf { it.source == JarIdentities.SHA1 } ?: return@mapNotNull null
            names[sha1]?.let { it to identity.coordinates }
        }
        val lines = suggestedRules(found.map { (path, coordinates) -> path.substringAfterLast('/') to coordinates }, ruleCount + 1,
            origin = if (IdentifyRepository.isArtifactory(url)) null else GroupRule.OPEN_SOURCE)
        if (lines.isEmpty()) return
        log.warn(
            "Vendor identify: {} jar(s) were recognised by a search for their SHA-1 ({}). To recognise them without a search, " +
                "add these lines to vendor.properties (or property(\"vendor.rule.<n>\", \"...\") in vendorDistributor { }); " +
                "jars a rule matches are not looked up{}:\n{}",
            found.size, found.joinToString { it.first },
            if (IdentifyRepository.isArtifactory(url)) ". Add open-source, vendor-public or vendor-private to each line" else "",
            lines.joinToString("\n") { "  $it" }
        )
    }

    private fun lookup(search: JarSearch, sha1: String, fileName: String): FoundIdentity? {
        choose(search.bySha1(sha1), fileName)?.let { return FoundIdentity(it, JarIdentities.SHA1) }
        val byName = search.byFileName(fileName)
        return choose(byName, fileName)?.let { FoundIdentity(it, JarIdentities.NAME) }
    }

    internal companion object {
        /**
         * `vendor.rule.<n>` lines, numbered from [firstNumber], one per group, for jars whose file name is
         * `<name>-<version>.jar` of their coordinates (only then does a rule give the same coordinates).
         */
        fun suggestedRules(jars: List<Pair<String, JarCoordinates>>, firstNumber: Int, origin: String?): List<String> {
            var n = firstNumber
            return jars.filter { (fileName, c) -> fileName == "${c.name}-${c.version}.jar" }
                .groupBy({ it.second.group }, { it.second.name })
                .toSortedMap()
                .map { (group, artifacts) ->
                    val alternatives = artifacts.distinct().sorted().joinToString("|") { quoteRegex(it) }
                    "vendor.rule.${n++}=^($alternatives)-(\\d[^/]*)\\.jar$ -> $group" + (origin?.let { " $it" } ?: "")
                }
        }

        private fun quoteRegex(name: String): String = name.replace(Regex("""[\\.^$|?*+()\[\]{}]""")) { "\\" + it.value }

        /**
         * One set of coordinates out of the hits: the only one, or, when the same file is published under several
         * coordinates (relocations, mirrors), the one whose `<name>-<version>` the file name starts with. `null` when the
         * hits still disagree.
         */
        fun choose(hits: List<JarCoordinates>, fileName: String): JarCoordinates? {
            val distinct = hits.distinct()
            if (distinct.size <= 1) return distinct.firstOrNull()
            val named = distinct.filter { fileName.startsWith("${it.name}-${it.version}") }
            if (named.size == 1) return named.single()
            val groups = (named.ifEmpty { distinct }).map { it.group }.distinct()
            return if (groups.size == 1) (named.ifEmpty { distinct }).minByOrNull { it.toString() } else null
        }
    }
}
