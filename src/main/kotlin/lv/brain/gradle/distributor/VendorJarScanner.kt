/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.core.CategoryRule
import lv.brain.gradle.core.GroupRule
import lv.brain.gradle.core.ScanExcludes
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.provider.Provider
import org.w3c.dom.Element
import java.io.File
import java.security.MessageDigest
import java.util.Properties
import java.util.jar.Attributes
import java.util.jar.JarFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Assigns a jar to a category by code, see [VendorDistributorSettingsExtension.classifier].
 *
 * Receives the jar path relative to the vendor directory (with `/` separators) and the jar file; returns the category
 * name, or `null` to leave the jar to the include patterns.
 */
typealias CategoryClassifier = (relativeUnixPath: String, jarFile: File) -> String?

data class SelectedJar(
    val file: File,
    val relativePath: String,
    val category: String
)

data class JarSelection(
    val jars: List<SelectedJar>,
    val skipped: List<String>,
    val defaulted: List<String> = emptyList()
)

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
    val singlePom: Element? by lazy { pomXmls.singleOrNull()?.let { VendorJarScanner.parsePom(it) } }
}

data class JarCoordinates(
    val group: String,
    val name: String,
    val version: String
)

object VendorJarScanner {
    const val IVY_DIR_NAME = "ivy"
    private const val GRADLE_PLUGINS_DIR = "META-INF/gradle-plugins/"

    /**
     * The jars below [vendorDir] that the distributor reads, without [scanExcludes]. With [categories], only the jars
     * one of them takes: jars outside every category are neither read nor fingerprinted.
     */
    fun jarTree(
        vendorDir: DirectoryProperty,
        scanExcludes: Provider<List<String>>,
        categories: Provider<List<CategoryRule>>? = null
    ): FileTree {
        val dirName = vendorDir.get().asFile.name
        val tree = vendorDir.asFileTree.matching {
            include("**/*.jar", "**/*.JAR")
            exclude(ScanExcludes.gradlePatterns(scanExcludes.getOrElse(emptyList()), dirName))
        }
        val rules = categories?.getOrElse(emptyList()).orEmpty()
        if (rules.isEmpty()) return tree
        return tree.matching {
            include { element -> element.isDirectory || rules.any { it.matches(element.relativePath.pathString, dirName) } }
        }
    }

    fun selectJars(
        vendorRoot: File,
        rules: List<CategoryRule>,
        classifier: CategoryClassifier?,
        fallbackCategory: String?,
        scanExcludes: List<String> = emptyList()
    ): JarSelection {
        if (!vendorRoot.isDirectory) return JarSelection(emptyList(), emptyList())

        val vendorDirName = vendorRoot.name
        val excludes = ScanExcludes(scanExcludes, vendorDirName)

        val candidates = vendorRoot.walkTopDown()
            .onEnter { dir -> dir == vendorRoot || !excludes.excludesDir(dir.relativeTo(vendorRoot).invariantSeparatorsPath) }
            .filter { it.isFile && it.extension.equals("jar", ignoreCase = true) }
            .map { it to it.relativeTo(vendorRoot).invariantSeparatorsPath }
            .filter { (_, relPath) -> !excludes.excludesFile(relPath) }
            .sortedBy { it.second }
            .toList()

        val selected = ArrayList<SelectedJar>(candidates.size)
        val skipped = ArrayList<String>()
        val defaulted = ArrayList<String>()
        for ((jar, relPath) in candidates) {
            val matched = classifier?.invoke(relPath, jar)
                ?: rules.firstOrNull { !it.catchAll && it.matches(relPath, vendorDirName) }?.category
                ?: rules.firstOrNull { it.catchAll && it.matches(relPath, vendorDirName) }?.category
            val category = matched ?: fallbackCategory
            if (matched == null && category != null) defaulted += relPath
            if (category == null) skipped += relPath else selected += SelectedJar(jar, relPath, category)
        }
        return JarSelection(selected, skipped, defaulted)
    }

    internal fun readFacts(jar: File): JarFacts = JarFile(jar).use { jf ->
        val reader = JarFactsReader(jf)
        jf.entries().asSequence().filter { !it.isDirectory }.forEach(reader::read)
        reader.result()
    }

    private class JarFactsReader(private val jar: JarFile) {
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
            if (moduleName == null && MODULE_INFO.matches(name)) {
                moduleName = runCatching { readModuleName(bytes(entry)) }.getOrNull()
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

    internal fun readModuleName(bytes: ByteArray): String? {
        var found: String? = null
        org.objectweb.asm.ClassReader(bytes).accept(
            object : org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                override fun visitModule(name: String?, access: Int, version: String?): org.objectweb.asm.ModuleVisitor? {
                    found = name
                    return null
                }
            },
            org.objectweb.asm.ClassReader.SKIP_CODE
        )
        return found
    }

    internal fun resolveCoordinates(
        jar: File,
        facts: JarFacts,
        category: String,
        defaultGroup: String,
        defaultVersion: String,
        groupRules: List<GroupRule>
    ): JarCoordinates = identify(jar, facts, category, defaultGroup, defaultVersion, groupRules).first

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
        category: String,
        defaultGroup: String,
        defaultVersion: String,
        groupRules: List<GroupRule>,
        found: FoundIdentity? = null
    ): Pair<JarCoordinates, String> {
        facts.pomProperties?.let { (g, a, v) -> return JarCoordinates(g, a, v) to IDENTITY_POM_PROPERTIES }
        fromPomXml(facts.singlePom)?.let { return it to IDENTITY_POM_XML }
        matchingRule(jar, groupRules, facts.definedClasses)?.let { (rule, match) ->
            val (fileName, fileVersion) = if (rule.packages.isEmpty()) jar.nameWithoutExtension to null else parseFileName(jar)
            val artifactName = match.groupValues.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: fileName
            val version = match.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() }
                ?: fileVersion
                ?: cleanVersion(facts.manifest?.getValue("Implementation-Version"))
                ?: defaultVersion
            return JarCoordinates(rule.group, artifactName, version) to IDENTITY_RULE
        }

        if (found?.source == JarIdentities.SHA1) return found.coordinates to IDENTITY_REPOSITORY_SHA1
        if (found?.source == JarIdentities.NAME) return found.coordinates to IDENTITY_REPOSITORY_NAME
        fromManifest(facts.manifest, jar, defaultGroup)?.let { coordinates ->
            if (coordinates.group != defaultGroup) return coordinates to IDENTITY_MANIFEST
            val guessed = guessGroup(facts) ?: return coordinates to IDENTITY_MANIFEST
            return coordinates.copy(group = guessed) to IDENTITY_MANIFEST_GUESSED
        }

        val group = "$defaultGroup.$category".replace('-', '.')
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

    internal fun sameContent(a: File, b: File): Boolean {
        if (a.length() != b.length()) return false
        fun sha256(f: File): ByteArray {
            val digest = MessageDigest.getInstance("SHA-256")
            f.inputStream().buffered(64 * 1024).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest()
        }
        return sha256(a).contentEquals(sha256(b))
    }

    internal fun secureDocumentBuilderFactory(): DocumentBuilderFactory =
        DocumentBuilderFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isExpandEntityReferences = false
        }

    private val DEFAULT_FILENAME_REGEX =
        Regex("""^([a-zA-Z0-9._-]+?)-(\d+(?:\.\d+)*(?:-[a-zA-Z0-9._-]+)?)\.jar$""")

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
        JarCoordinates(manifestGroup ?: defaultGroup, safeSegment(name), version)
    }.getOrNull()
}
