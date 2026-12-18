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

object VendorJarScanner {
    const val IVY_DIR_NAME = "ivy"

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

    internal fun readFacts(jar: File): JarFacts = RecognitionEngine.readFacts(jar, ::readModuleName)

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

    internal fun identify(
        jar: File,
        facts: JarFacts,
        category: String,
        defaultGroup: String,
        defaultVersion: String,
        groupRules: List<GroupRule>,
        found: FoundIdentity? = null
    ): Pair<JarCoordinates, String> =
        RecognitionEngine.identify(jar, facts, category, defaultGroup, defaultVersion, groupRules, found)

    internal fun matchingRule(jar: File, groupRules: List<GroupRule>, classes: Collection<String>): Pair<GroupRule, MatchResult>? =
        RecognitionEngine.matchingRule(jar, groupRules, classes)

    internal const val IDENTITY_POM_PROPERTIES = RecognitionEngine.IDENTITY_POM_PROPERTIES
    internal const val IDENTITY_POM_XML = RecognitionEngine.IDENTITY_POM_XML
    internal const val IDENTITY_MANIFEST = RecognitionEngine.IDENTITY_MANIFEST
    internal const val IDENTITY_MANIFEST_GUESSED = RecognitionEngine.IDENTITY_MANIFEST_GUESSED
    internal const val IDENTITY_RULE = RecognitionEngine.IDENTITY_RULE
    internal const val IDENTITY_FILE_NAME = RecognitionEngine.IDENTITY_FILE_NAME
    internal const val IDENTITY_REPOSITORY_SHA1 = RecognitionEngine.IDENTITY_REPOSITORY_SHA1
    internal const val IDENTITY_REPOSITORY_NAME = RecognitionEngine.IDENTITY_REPOSITORY_NAME
    internal val PUBLISHED_IDENTITIES = RecognitionEngine.PUBLISHED_IDENTITIES

    internal fun parseFileName(jar: File) = RecognitionEngine.parseFileName(jar)
    internal fun parsePom(bytes: ByteArray): Element? = RecognitionEngine.parsePom(bytes)
    internal fun secureDocumentBuilderFactory(): DocumentBuilderFactory = RecognitionEngine.secureDocumentBuilderFactory()
    internal fun cleanVersion(raw: String?) = RecognitionEngine.cleanVersion(raw)
    internal fun usableGroup(raw: String?) = RecognitionEngine.usableGroup(raw)
    internal fun mainPackage(classes: Collection<String>) = RecognitionEngine.mainPackage(classes)
}
