/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.core.GroupRule
import lv.brain.gradle.core.LicensePolicy
import org.w3c.dom.Element
import java.io.File
import java.security.MessageDigest
import java.util.Properties
import java.util.jar.Attributes
import java.util.jar.JarFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

internal class JarFacts(
    val pomProperties: Triple<String, String, String>?,
    val pomXmls: List<ByteArray>,
    val manifest: Attributes?,
    val definedClasses: Set<String>,
    val pluginIds: List<String> = emptyList(),
    val contentKey: String = "",
    val explicitModuleName: String? = null
) {
    val automaticModuleName: String? get() = manifest?.getValue("Automatic-Module-Name")?.trim()?.takeIf { it.isNotEmpty() }
    val licenses: List<String> by lazy { PomModel.licenses(this) }
    val singlePom: Element? by lazy { pomXmls.singleOrNull()?.let { RecognitionEngine.parsePom(it) } }
}

data class JarCoordinates(
    val group: String,
    val name: String,
    val version: String
)

/**
 * Coordinates a repository gave a jar.
 *
 * @property source [FoundIdentity.SHA1] when the repository holds exactly this file, [FoundIdentity.NAME] when it holds
 *   a file of the same name (the vendor's copy differs, or the repository cannot search by checksum).
 */
internal data class FoundIdentity(val coordinates: JarCoordinates, val source: String, val repositoryPath: String? = null) {
    companion object {
        const val SHA1 = "sha1"
        const val NAME = "name"
    }
}

internal object RecognitionEngine {
    /** Exclusions apply before sending even a checksum. A missing group cannot disprove a match. */
    class MavenExclusions(raw: String, excludedLicenses: String = "") {
        private val licenses = excludedLicenses.split(',').map(String::trim).filter(String::isNotEmpty)
        private val files = mutableListOf<Regex>()
        private val coordinates = mutableListOf<Pair<Regex, Regex>>()

        init {
            for (pattern in raw.split(',').map(String::trim).filter(String::isNotEmpty)) {
                val parts = pattern.split(':')
                require(parts.size <= 2 && parts.all { it.isNotBlank() && it.none(Char::isWhitespace) } &&
                    pattern.none { it in "/\\[]{}" } && (parts.size == 2 || pattern.endsWith(".jar") || pattern.endsWith("*"))
                ) { "Invalid vendor.maven.exclude. Use vendor.maven.exclude=acme-*.jar,com.acme:*,*:internal-*" }
                if (parts.size == 1) files.add(glob(pattern))
                else coordinates.add(glob(parts[0]) to glob(parts[1]))
            }
        }

        private fun glob(value: String) = Regex(value.split('*').joinToString(".*") { Regex.escape(it) })

        fun matches(file: File, id: JarCoordinates): Boolean =
            files.any { it.matches(file.name) } || coordinates.any { (g, a) -> g.matches(id.group) && a.matches(id.name) }

        fun excludesLicense(facts: JarFacts, rule: GroupRule? = null): Boolean {
            if (licenses.isEmpty()) return false
            val local = facts.licenses + listOfNotNull(rule?.license)
            return local.any { name ->
                val id = LicensePolicy.normalize(name)
                licenses.any { LicensePolicy.matches(it, name) || LicensePolicy.matches(it, id) }
            }
        }

        fun blocksSearch(file: File, facts: JarFacts): Boolean {
            if (files.any { it.matches(file.name) } || excludesLicense(facts)) return true
            if (coordinates.isEmpty()) return false
            val (local, source) = identify(file, facts, null, "", "", emptyList())
            return coordinates.any { (g, a) ->
                a.matches(local.name) && (source != IDENTITY_MANIFEST || local.group.isBlank() || g.matches(local.group))
            }
        }
    }

    private const val GRADLE_PLUGINS_DIR = "META-INF/gradle-plugins/"

    internal fun readFacts(jar: File, moduleReader: ((ByteArray) -> String?)? = null): JarFacts = JarFile(jar).use { jf ->
        val reader = JarFactsReader(jf, moduleReader)
        jf.entries().asSequence().filter { !it.isDirectory }.forEach(reader::read)
        reader.result()
    }

    private class JarFactsReader(private val jar: JarFile, private val moduleReader: ((ByteArray) -> String?)?) {
        private var pomProperties: Triple<String, String, String>? = null
        private var pomPropertiesCount = 0
        private val pomXmls = mutableListOf<ByteArray>()
        private val classes = HashSet<String>()
        private val pluginIds = sortedSetOf<String>()
        private val manifest: Attributes? = runCatching { jar.manifest?.mainAttributes }.getOrNull()
        private val fingerprint = java.util.TreeMap<String, String>()
        private var moduleName: String? = null

        fun read(entry: java.util.jar.JarEntry) {
            val name = entry.name
            fingerprint[name] = "${entry.crc}:${entry.size}"
            if (moduleReader != null && moduleName == null && MODULE_INFO.matches(name)) {
                moduleName = runCatching { moduleReader?.invoke(bytes(entry)) }.getOrNull()
            }
            when {
                name.startsWith(MAVEN_DIR) && name.endsWith("/pom.properties") -> readPomProperties(entry)
                name.startsWith(MAVEN_DIR) && name.endsWith("/pom.xml") -> pomXmls += bytes(entry)
                isPluginDescriptor(name) -> name.removePrefix(GRADLE_PLUGINS_DIR).removeSuffix(".properties").takeIf { it.isNotEmpty() }?.let { pluginIds += it }
                isClass(name) -> classes += name.removeSuffix(".class")
            }
        }

        private fun bytes(entry: java.util.jar.JarEntry): ByteArray = jar.getInputStream(entry).use { it.readBytes() }

        private fun readPomProperties(entry: java.util.jar.JarEntry) {
            pomPropertiesCount++
            if (pomProperties != null) return
            val props = Properties().apply { jar.getInputStream(entry).use { load(it) } }
            fun value(key: String) = props.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
            val g = value("groupId") ?: return
            val a = value("artifactId") ?: return
            val v = value("version") ?: return
            pomProperties = Triple(g, a, v)
        }

        private fun isPluginDescriptor(name: String) =
            name.startsWith(GRADLE_PLUGINS_DIR) && name.endsWith(".properties") && '/' !in name.removePrefix(GRADLE_PLUGINS_DIR)

        private fun isClass(name: String) =
            name.endsWith(".class") && !name.startsWith("META-INF/") && name != "module-info.class" && name != "package-info.class"

        fun result(): JarFacts {
            val digest = MessageDigest.getInstance("SHA-256")
            for ((name, value) in fingerprint) digest.update("$name\u0000$value\n".toByteArray(Charsets.UTF_8))
            val contentKey = digest.digest().joinToString("") { "%02x".format(it) }
            return JarFacts(pomProperties.takeIf { pomPropertiesCount == 1 }, pomXmls, manifest, classes, pluginIds.toList(), contentKey, moduleName)
        }

        private companion object {
            const val MAVEN_DIR = "META-INF/maven/"
            val MODULE_INFO = Regex("(META-INF/versions/\\d+/)?module-info\\.class")
        }
    }

    /**
     * The coordinates of a jar and where they come from, in this order: its own `pom.properties` or `pom.xml`, a
     * `vendor.rule.<n>` (jars a rule matches are not looked up), a repository that holds exactly this file ([found] by
     * SHA-1), a repository file of the same name ([found] by name), the manifest, and the file name. A manifest that
     * gives a name and a version but no group gets a group guessed from the jar's module name or packages
     * ([IDENTITY_MANIFEST_GUESSED]); without any, the default group.
     */
    internal fun identify(
        jar: File,
        facts: JarFacts,
        category: String?,
        defaultGroup: String,
        defaultVersion: String,
        groupRules: List<GroupRule>,
        found: FoundIdentity? = null,
        lookup: (() -> FoundIdentity?)? = null
    ): Pair<JarCoordinates, String> {
        facts.pomProperties?.let { (g, a, v) -> return JarCoordinates(g, a, v) to IDENTITY_POM_PROPERTIES }
        fromPomXml(facts.singlePom)?.let { return it to IDENTITY_POM_XML }
        matchingRule(jar, groupRules, facts.definedClasses)?.let { (rule, match) ->
            val captured = match.groupValues.getOrNull(1)?.takeIf { it.isNotEmpty() }
            val explicitVersion = match.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() }
            val stem = jar.nameWithoutExtension
            val (artifactName, fileVersion) = if (explicitVersion == null && (captured == null || captured == stem)) {
                parseFileName(jar)
            } else (captured ?: stem) to null
            val declaredVersion = explicitVersion ?: cleanVersion(facts.manifest?.getValue("Implementation-Version"))
            val version = fileVersion ?: declaredVersion ?: defaultVersion
            val name = if (fileVersion == null && declaredVersion != null) {
                withoutVersion(artifactName, version)
            } else artifactName
            return JarCoordinates(rule.group, name, version) to IDENTITY_RULE
        }

        val resolved = found ?: lookup?.invoke()
        if (resolved?.source == FoundIdentity.SHA1) return resolved.coordinates to IDENTITY_REPOSITORY_SHA1
        if (resolved?.source == FoundIdentity.NAME) return resolved.coordinates to IDENTITY_REPOSITORY_NAME
        val manifest = fromManifest(facts.manifest, jar, defaultGroup)
        if (manifest == null || manifest.group == defaultGroup) {
            val (artifact, version) = parseFileName(jar)
            if (version != null && facts.pomXmls.size <= 1 && (manifest == null || manifest.version == version)) {
                val matches = catalogue.filter { (pattern, group, prefix) ->
                    pattern.matches(artifact) && (group != "org.hibernate.orm" || (version.substringBefore('.').toIntOrNull() ?: 0) >= 6) &&
                        facts.definedClasses.any { it.startsWith(prefix) }
                }
                matches.singleOrNull()?.let { return JarCoordinates(it.second, artifact, version) to "catalogue" }
            }
        }
        manifest?.let { coordinates ->
            if (coordinates.group != defaultGroup) return coordinates to IDENTITY_MANIFEST
            val guessed = guessGroup(facts) ?: return coordinates to IDENTITY_MANIFEST
            return coordinates.copy(group = guessed) to IDENTITY_MANIFEST_GUESSED
        }

        val group = if (category == null) defaultGroup else "$defaultGroup.$category".replace('-', '.')
        val (fileArtifact, fileVersion) = parseFileName(jar)
        return JarCoordinates(group, fileArtifact, fileVersion ?: defaultVersion) to IDENTITY_FILE_NAME
    }

    /** The first rule that takes [jar], by its file name or the packages of its [classes] (internal names). */
    internal fun matchingRule(jar: File, groupRules: List<GroupRule>, classes: Collection<String>): Pair<GroupRule, MatchResult>? =
        groupRules.firstNotNullOfOrNull { rule -> rule.match(jar.name, classes)?.let { rule to it } }

    internal const val IDENTITY_POM_PROPERTIES = "pom.properties"
    internal const val IDENTITY_POM_XML = "pom.xml"
    internal const val IDENTITY_MANIFEST = "manifest"

    /** Name and version from the manifest, the group guessed from the module name or the packages of the jar. */
    internal const val IDENTITY_MANIFEST_GUESSED = "manifest-guessed"
    internal const val IDENTITY_RULE = "rule"
    internal const val IDENTITY_FILE_NAME = "file-name"
    internal const val IDENTITY_REPOSITORY_SHA1 = "repository-sha1"
    internal const val IDENTITY_REPOSITORY_NAME = "repository-name"

    /** Identities that say the jar is published in a Maven repository under these coordinates. */
    internal val PUBLISHED_IDENTITIES = setOf(IDENTITY_POM_PROPERTIES, IDENTITY_POM_XML, IDENTITY_REPOSITORY_SHA1)

    internal fun parseFileName(jar: File): Pair<String, String?> {
        val match = DEFAULT_FILENAME_REGEX.matchEntire(jar.name)
        return if (match != null) match.groupValues[1] to match.groupValues[2] else jar.nameWithoutExtension to null
    }

    internal fun secureDocumentBuilderFactory(): DocumentBuilderFactory =
        DocumentBuilderFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isExpandEntityReferences = false
        }

    private val catalogue by lazy {
        requireNotNull(RecognitionEngine::class.java.getResourceAsStream("/lv/brain/artifact/catalogue.tsv"))
            .bufferedReader().useLines { rows ->
                rows.filterNot { it.isBlank() || it.startsWith("#") }.map { row ->
                    val (pattern, group, pkg) = row.split(' ')
                    Triple(Regex(pattern), group, pkg.replace('.', '/') + "/")
                }.toList()
            }
    }

    internal fun confidence(identity: String): String = when (identity) {
        IDENTITY_REPOSITORY_SHA1 -> "Repository hash match"
        IDENTITY_POM_PROPERTIES, IDENTITY_POM_XML, IDENTITY_MANIFEST -> "Declared"
        IDENTITY_RULE -> "Configured"
        "catalogue" -> "Filename and package match"
        IDENTITY_MANIFEST_GUESSED, IDENTITY_REPOSITORY_NAME -> "Suggested"
        else -> "Unconfirmed"
    }

    private val DEFAULT_FILENAME_REGEX
 =
        Regex("""^([a-zA-Z0-9._-]+?)-(\d+(?:\.\d+)*(?:[.](?:RELEASE|Final|GA|RC\d+|M\d+))?(?:-[a-zA-Z0-9._-]+)?)\.jar$""")

    internal fun parsePom(bytes: ByteArray): Element? = runCatching {
        secureDocumentBuilderFactory().newDocumentBuilder().parse(bytes.inputStream()).documentElement
            ?.takeIf { it.tagName == "project" || it.localName == "project" }
    }.getOrNull()

    private fun fromPomXml(pom: Element?): JarCoordinates? = runCatching {
        val root = pom ?: return null

        fun direct(parent: Element, tag: String): String? {
            val children = parent.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i) as? Element ?: continue
                if (child.tagName == tag) return child.textContent?.trim()?.takeIf { it.isNotEmpty() }
            }
            return null
        }

        val parent = (0 until root.childNodes.length)
            .mapNotNull { root.childNodes.item(it) as? Element }
            .firstOrNull { it.tagName == "parent" }

        val group = direct(root, "groupId") ?: parent?.let { direct(it, "groupId") } ?: return null
        val artifact = direct(root, "artifactId") ?: return null
        val version = direct(root, "version") ?: parent?.let { direct(it, "version") } ?: return null
        if (group.contains("\${") || version.contains("\${")) return null
        JarCoordinates(group, artifact, version)
    }.getOrNull()

    private val VERSION_TOKEN = Regex("""^[0-9A-Za-z][0-9A-Za-z._+\-]*$""")

    private val GROUP_LIKE = Regex("""^[a-z][a-z0-9_]*(?:\.[a-z][a-z0-9_-]*){2,}$""")

    internal fun cleanVersion(raw: String?): String? =
        raw?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.takeIf { VERSION_TOKEN.matches(it) }

    private val PLACEHOLDER_GROUPS = setOf("undefined", "unknown", "null", "none", "n/a", "na", "tbd", "todo", "default", "-")
    private val GROUP_ID = Regex("""[A-Za-z_][A-Za-z0-9_.-]*""")

    /**
     * A group for a jar whose manifest names none, from the first of these that has at least two segments:
     * `Automatic-Module-Name` or `Bundle-SymbolicName` without its last segment (`com.acme.client.api` gives
     * `com.acme.client`, `org.example.engine` gives `org.example`), or the package most of its classes are in. At most
     * three segments are kept.
     */
    internal fun guessGroup(facts: JarFacts): String? {
        val symbolicName = facts.manifest?.getValue("Bundle-SymbolicName")?.substringBefore(";")?.trim()
        // Spring Security shortens the Java module prefix but retains its Maven group in the packages.
        if (facts.automaticModuleName?.startsWith("spring.security.") == true &&
            mainPackage(facts.definedClasses) == "org.springframework.security"
        ) return "org.springframework.security"
        val fromModuleNames = listOf(facts.automaticModuleName, symbolicName)
            .mapNotNull { name -> name?.takeIf { it.count { c -> c == '.' } >= 2 }?.substringBeforeLast('.') }
        return (fromModuleNames + listOfNotNull(mainPackage(facts.definedClasses)))
            .firstNotNullOfOrNull(::packageGroup)
    }

    private val PACKAGE_SEGMENT = Regex("[a-z][a-z0-9_]*")

    private fun packageGroup(name: String): String? {
        val segments = name.trim().split('.')
        if (segments.size < 2 || segments.any { !PACKAGE_SEGMENT.matches(it) }) return null
        return segments.take(3).joinToString(".")
    }

    /** The package most of [classes] (internal names) are in: three segments when nearly all share them, else two. */
    internal fun mainPackage(classes: Collection<String>): String? {
        val packages = classes.filter { '/' in it && !it.startsWith("META-INF/") && !it.endsWith("module-info") && !it.endsWith("package-info") }
            .map { it.substringBeforeLast('/').replace('/', '.') }
        if (packages.isEmpty()) return null
        for (depth in 3 downTo 2) {
            val counts = packages.filter { it.count { c -> c == '.' } >= depth - 1 }
                .groupingBy { it.split('.').take(depth).joinToString(".") }.eachCount()
            val best = counts.maxByOrNull { it.value } ?: continue
            if (depth == 2 || best.value >= packages.size * 0.9) return best.key
        }
        return packages.first()
    }

    internal fun usableGroup(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value.lowercase() in PLACEHOLDER_GROUPS || !GROUP_ID.matches(value)) return null
        if ('.' !in value && value != value.lowercase()) return null
        return value
    }

    private fun safeSegment(value: String): String =
        value.trim().replace(Regex("[^A-Za-z0-9._+-]+"), "-").trim('-')

    private fun withoutVersion(name: String, version: String): String =
        name.removeSuffix("-$version").ifEmpty { name }

    private fun fromManifest(attrs: Attributes?, jar: File, defaultGroup: String): JarCoordinates? = runCatching {
        attrs ?: return null
        val symbolicName = attrs.getValue("Bundle-SymbolicName")?.substringBefore(";")?.trim()?.takeIf { it.isNotEmpty() }
        val implTitle = attrs.getValue("Implementation-Title")?.trim()?.takeIf { it.isNotEmpty() }
        val vendorId = usableGroup(attrs.getValue("Implementation-Vendor-Id"))
        val titleIsGroup = symbolicName == null && implTitle != null && GROUP_LIKE.matches(implTitle)
        val manifestGroup = vendorId ?: implTitle.takeIf { titleIsGroup }

        val version = listOf("Bundle-Version", "Implementation-Version", "Specification-Version")
            .firstNotNullOfOrNull { cleanVersion(attrs.getValue(it)) }
        if (version == null) {
            // No version: only the group is worth taking; the name and version come from the file name.
            val (fileName, fileVersion) = parseFileName(jar)
            return JarCoordinates(manifestGroup ?: return null, safeSegment(fileName), fileVersion ?: return null)
        }

        val name = when {
            symbolicName != null -> symbolicName
            titleIsGroup -> parseFileName(jar).first
            implTitle != null -> implTitle
            else -> return null
        }
        JarCoordinates(manifestGroup ?: defaultGroup, withoutVersion(safeSegment(name), version), version)
    }.getOrNull()
}
